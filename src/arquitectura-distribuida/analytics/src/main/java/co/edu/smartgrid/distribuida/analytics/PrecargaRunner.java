package co.edu.smartgrid.distribuida.analytics;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.nio.file.Path;

/**
 * Comando de precarga: se activa con el perfil {@code precarga} (sin servidor web). Lee la ruta de la telemetría de la
 * variable de entorno {@code TELEMETRIA_CSV}, la carga con COPY, registra filas y tiempo total y termina el proceso.
 * El archivo (47 GB) no está en el repositorio (ADR 0004): ver docs/despliegue-sala.md.
 */
@Component
@Profile("precarga")
@Order(10)
public class PrecargaRunner implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(PrecargaRunner.class);

    private final EtlIngestor carga;
    private final ApplicationContext contexto;
    private final String csv;
    private final long filasPorBloque;
    private final boolean truncar;
    private final boolean salirAlTerminar;

    public PrecargaRunner(EtlIngestor carga, ApplicationContext contexto,
                          @Value("${smartgrid.precarga.csv:}") String csv,
                          @Value("${smartgrid.precarga.filas-por-bloque:10000000}") long filasPorBloque,
                          @Value("${smartgrid.precarga.truncar:false}") boolean truncar,
                          @Value("${smartgrid.precarga.salir-al-terminar:true}") boolean salirAlTerminar) {
        this.carga = carga;
        this.contexto = contexto;
        this.csv = csv;
        this.filasPorBloque = filasPorBloque;
        this.truncar = truncar;
        this.salirAlTerminar = salirAlTerminar;
    }

    @Override
    public void run(ApplicationArguments args) {
        int codigo = 0;
        try {
            if (csv.isBlank()) {
                throw new IllegalArgumentException("Defina la variable de entorno TELEMETRIA_CSV con la ruta de la "
                        + "telemetría (telemetria_ami_piloto.csv)");
            }
            EtlIngestor.Resultado r = carga.cargar(Path.of(csv), filasPorBloque, truncar);
            LOG.info("PRECARGA OK: {} filas, {} s", r.filas(), String.format("%.1f", r.duracion().toNanos() / 1e9));
        } catch (RuntimeException e) {
            LOG.error("PRECARGA FALLÓ: {}", e.getMessage(), e);
            codigo = 1;
            if (!salirAlTerminar) {
                throw e;
            }
        }
        if (salirAlTerminar) {
            final int salida = codigo;
            System.exit(SpringApplication.exit(contexto, () -> salida));
        }
    }
}
