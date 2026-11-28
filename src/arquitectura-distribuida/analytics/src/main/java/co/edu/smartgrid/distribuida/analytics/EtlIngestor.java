package co.edu.smartgrid.distribuida.analytics;

import co.edu.smartgrid.comun.energia.TransformadorTelemetria;
import org.postgresql.PGConnection;
import org.postgresql.copy.CopyManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;

/**
 * ETL-Ingestor del DataWarehouse (ADR 0019): carga la telemetría del año en {@code analitica.lectura_historica} con {@code COPY} (CopyManager de
 * PgJDBC, ADR 0010), recorriendo el archivo en streaming y convirtiendo la potencia a vatios enteros. Es una carga única
 * que se mide aparte del análisis (ADR 0012). Cada bloque de filas es un {@code COPY} con su propia transacción.
 *
 * <p>Una fila fuera de 2025 hace fallar la carga (la tabla solo tiene particiones de 2025: ADR 0015). Si la carga falla
 * a mitad, los bloques ya confirmados quedan; se repite con {@code truncar}.
 */
@Component
@Profile("precarga")
public class EtlIngestor {

    private static final Logger LOG = LoggerFactory.getLogger(EtlIngestor.class);

    private static final String COPY = "COPY analitica.lectura_historica (dispositivo_id, transformador_id, ts, "
            + "voltaje_rms, potencia_w, energia_acumulada_kwh, codigo_evento) FROM STDIN WITH (FORMAT csv)";

    /** Resumen de una carga. */
    public record Resultado(long filas, int bloques, Duration duracion) {
        public double filasPorSegundo() {
            double s = duracion.toNanos() / 1e9;
            return s == 0 ? 0 : filas / s;
        }
    }

    private final DataSource dataSource;

    public EtlIngestor(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * @param csv            telemetría (nunca se lee completa en memoria)
     * @param filasPorBloque filas por {@code COPY} y por transacción
     * @param truncar        vaciar la tabla antes de cargar; si es false y la tabla tiene filas, falla
     */
    public Resultado cargar(Path csv, long filasPorBloque, boolean truncar) {
        if (!Files.isReadable(csv)) {
            throw new IllegalArgumentException("No se puede leer el archivo de telemetría: " + csv);
        }
        long inicio = System.nanoTime();
        long filas = 0;
        int bloques = 0;
        try (Connection con = dataSource.getConnection()) {
            con.setAutoCommit(false);
            try (Statement st = con.createStatement()) {
                st.execute("SET TIME ZONE 'UTC'");      // los timestamps sin zona del dataset son UTC (ADR 0005)
                if (truncar) {
                    LOG.warn("PRECARGA_TRUNCAR: se vacía analitica.lectura_historica");
                    st.execute("TRUNCATE analitica.lectura_historica");
                    con.commit();
                } else if (hayFilas(st)) {
                    throw new IllegalStateException("analitica.lectura_historica ya tiene datos: la precarga es única. "
                            + "Para repetirla use PRECARGA_TRUNCAR=true");
                }
            }
            CopyManager copia = con.unwrap(PGConnection.class).getCopyAPI();
            try (BufferedReader lector = new BufferedReader(new InputStreamReader(Files.newInputStream(csv),
                    StandardCharsets.UTF_8), 1 << 20);
                 TransformadorTelemetria origen = new TransformadorTelemetria(lector, filasPorBloque)) {
                LOG.info("Precarga: {} (bloques de {} filas)", csv, filasPorBloque);
                while (true) {
                    origen.siguienteBloque();
                    long copiadas;
                    try {
                        copiadas = copia.copyIn(COPY, origen);
                    } catch (SQLException | RuntimeException e) {
                        con.rollback();
                        throw e;
                    }
                    if (origen.filasDelBloque() == 0) {
                        con.rollback();
                        break;
                    }
                    con.commit();
                    filas += copiadas;
                    bloques++;
                    LOG.info("Precarga: bloque {} confirmado, {} filas en total", bloques, filas);
                    if (!origen.hayMas()) {
                        break;
                    }
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Falló la carga con COPY tras " + filas + " filas: " + e.getMessage(), e);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Duration duracion = Duration.ofNanos(System.nanoTime() - inicio);
        Resultado r = new Resultado(filas, bloques, duracion);
        LOG.info("Precarga terminada: {} filas en {} bloques, {} s ({} filas/s)", filas, bloques,
                String.format("%.1f", duracion.toNanos() / 1e9), Math.round(r.filasPorSegundo()));
        return r;
    }

    private static boolean hayFilas(Statement st) throws SQLException {
        try (ResultSet rs = st.executeQuery("SELECT EXISTS (SELECT 1 FROM analitica.lectura_historica)")) {
            rs.next();
            return rs.getBoolean(1);
        }
    }
}
