package co.edu.smartgrid.monolito.persistencia;

import co.edu.smartgrid.comun.energia.Potencia;
import co.edu.smartgrid.comun.modelo.Datagrama;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** PersistenceAPI: lecturas de tiempo real ({@code operacion.lectura}). */
@Repository
public class LecturaRepository {

    /**
     * Una sola sentencia por lote: {@code INSERT … SELECT unnest(…) ON CONFLICT DO NOTHING RETURNING}. Devuelve
     * exactamente los datagramas nuevos (los demás ya existían: duplicados) sin una ida a la base por fila.
     */
    private static final String INSERTAR = """
            INSERT INTO operacion.lectura (datagrama_id, lote_id, dispositivo_id, transformador_id, ts, voltaje_rms,
                                           potencia_w, energia_acumulada_kwh, codigo_evento, emitido_en, recibido_en)
            SELECT u.id, ?, u.disp, u.trafo, u.ts::timestamptz, u.volt, u.pot, u.en, u.cod, u.emit::timestamptz,
                   ?::timestamptz
              FROM unnest(?::uuid[], ?::text[], ?::text[], ?::text[], ?::numeric[], ?::int[], ?::numeric[],
                          ?::text[], ?::text[]) AS u(id, disp, trafo, ts, volt, pot, en, cod, emit)
            ON CONFLICT (datagrama_id) DO NOTHING
            RETURNING datagrama_id
            """;

    private final JdbcTemplate jdbc;

    public LecturaRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Inserta los datagramas con {@code ON CONFLICT (datagrama_id) DO NOTHING}; {@code recibido_en} lo fija el backend.
     * Los datagramas deben estar validados (potencia en rango de {@code int}). Los instantes viajan como texto
     * ISO-8601 con {@code Z} y se convierten en la base: no dependen de la zona horaria de la JVM (ADR 0005).
     *
     * @return los ids realmente insertados
     */
    public Set<UUID> insertarNuevas(UUID loteId, Instant recibidoEn, List<Datagrama> datagramas) {
        if (datagramas.isEmpty()) {
            return Set.of();
        }
        int n = datagramas.size();
        UUID[] ids = new UUID[n];
        String[] dispositivos = new String[n];
        String[] transformadores = new String[n];
        String[] ts = new String[n];
        BigDecimal[] voltajes = new BigDecimal[n];
        Integer[] potencias = new Integer[n];
        BigDecimal[] energias = new BigDecimal[n];
        String[] codigos = new String[n];
        String[] emitidos = new String[n];
        for (int i = 0; i < n; i++) {
            Datagrama d = datagramas.get(i);
            ids[i] = d.id();
            dispositivos[i] = d.medidorId();
            transformadores[i] = d.transformadorId();
            ts[i] = d.timestamp().toString();
            voltajes[i] = d.voltajeRms();
            potencias[i] = (int) Potencia.vatios(d.potenciaActivaKw());
            energias[i] = d.energiaAcumuladaKwh();
            codigos[i] = d.codigoEvento();
            emitidos[i] = d.emitidoEn().toString();
        }
        return jdbc.execute((ConnectionCallback<Set<UUID>>) con -> {
            try (PreparedStatement ps = con.prepareStatement(INSERTAR)) {
                ps.setObject(1, loteId);
                ps.setString(2, recibidoEn.toString());
                ps.setArray(3, con.createArrayOf("uuid", ids));
                ps.setArray(4, con.createArrayOf("text", dispositivos));
                ps.setArray(5, con.createArrayOf("text", transformadores));
                ps.setArray(6, con.createArrayOf("text", ts));
                ps.setArray(7, con.createArrayOf("numeric", voltajes));
                ps.setArray(8, con.createArrayOf("int4", potencias));
                ps.setArray(9, con.createArrayOf("numeric", energias));
                ps.setArray(10, con.createArrayOf("text", codigos));
                ps.setArray(11, con.createArrayOf("text", emitidos));
                Set<UUID> insertados = new HashSet<>();
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        insertados.add(rs.getObject(1, UUID.class));
                    }
                }
                return insertados;
            }
        });
    }
}
