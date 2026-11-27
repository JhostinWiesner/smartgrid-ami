package co.edu.smartgrid.distribuida.processing;

import co.edu.smartgrid.comun.energia.Potencia;
import co.edu.smartgrid.comun.modelo.Datagrama;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Implementación JDBC directa de {@link PersistenceAPI} contra PostgreSQL ({@code operacion}). */
@Repository
@ConditionalOnProperty(name = "smartgrid.processing.persistence-mode", havingValue = "jdbc", matchIfMissing = true)
public class JdbcPersistenceAPI implements PersistenceAPI {

    private static final String INSERT_LECTURAS = """
            INSERT INTO operacion.lectura (datagrama_id, lote_id, dispositivo_id, transformador_id, ts, voltaje_rms,
                                           potencia_w, energia_acumulada_kwh, codigo_evento, emitido_en, recibido_en)
            SELECT u.id, ?, u.disp, u.trafo, u.ts::timestamptz, u.volt, u.pot, u.en, u.cod, u.emit::timestamptz,
                   ?::timestamptz
              FROM unnest(?::uuid[], ?::text[], ?::text[], ?::text[], ?::numeric[], ?::int[], ?::numeric[],
                          ?::text[], ?::text[]) AS u(id, disp, trafo, ts, volt, pot, en, cod, emit)
            ON CONFLICT (datagrama_id) DO NOTHING
            RETURNING datagrama_id
            """;

    private static final String INSERT_EVENTO = """
            INSERT INTO operacion.evento (evento_id, origen, dispositivo_id, transformador_id, codigo, desconocido,
                                          categoria, prioridad, estado_resultante, cuadrilla_id, referencia_externa,
                                          ocurrido_en)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (evento_id) DO NOTHING
            """;

    private final JdbcTemplate jdbc;

    public JdbcPersistenceAPI(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Set<UUID> insertNewReadings(UUID loteId, Instant recibidoEn, List<Datagrama> datagramas) {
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
            try (PreparedStatement ps = con.prepareStatement(INSERT_LECTURAS)) {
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

    @Override
    public void insertEvents(List<FilaEvento> eventos) {
        if (!eventos.isEmpty()) {
            jdbc.batchUpdate(INSERT_EVENTO, eventos, 500, JdbcPersistenceAPI::setEventParams);
        }
    }

    @Override
    public boolean insertEventIfNew(FilaEvento e) {
        return jdbc.update(INSERT_EVENTO, ps -> setEventParams(ps, e)) > 0;
    }

    @Override
    public void saveStates(List<FilaEstado> estados) {
        if (estados.isEmpty()) {
            return;
        }
        jdbc.batchUpdate("""
                INSERT INTO operacion.estado_actual (tipo_elemento, elemento_id, estado, estado_persistente, desde)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (tipo_elemento, elemento_id) DO UPDATE SET estado = EXCLUDED.estado,
                    estado_persistente = EXCLUDED.estado_persistente, desde = EXCLUDED.desde,
                    actualizado_en = clock_timestamp()
                """, estados, 500, (ps, f) -> {
            ps.setString(1, f.tipo());
            ps.setString(2, f.id());
            ps.setString(3, f.estado());
            ps.setString(4, f.persistente());
            ps.setTimestamp(5, Timestamp.from(f.desde()));
        });
    }

    @Override
    public void recordStateChanges(List<FilaCambio> cambios) {
        if (cambios.isEmpty()) {
            return;
        }
        jdbc.batchUpdate("""
                INSERT INTO operacion.cambio_estado (tipo_elemento, elemento_id, estado_anterior, estado_nuevo,
                                                     causa_id, ocurrido_en)
                VALUES (?, ?, ?, ?, ?, ?)
                """, cambios, 500, (ps, c) -> {
            ps.setString(1, c.tipo());
            ps.setString(2, c.id());
            ps.setString(3, c.anterior());
            ps.setString(4, c.nuevo());
            ps.setObject(5, c.causaId());
            ps.setTimestamp(6, Timestamp.from(c.ocurridoEn()));
        });
    }

    @Override
    public List<FilaEstado> loadAllStates() {
        return jdbc.query("SELECT tipo_elemento, elemento_id, estado, estado_persistente, desde "
                + "FROM operacion.estado_actual", (rs, n) -> new FilaEstado(
                rs.getString("tipo_elemento"),
                rs.getString("elemento_id"),
                rs.getString("estado"),
                rs.getString("estado_persistente"),
                rs.getTimestamp("desde").toInstant()));
    }

    private static void setEventParams(PreparedStatement ps, FilaEvento e) throws SQLException {
        ps.setObject(1, e.eventoId());
        ps.setString(2, e.origen());
        ps.setString(3, e.dispositivoId());
        ps.setString(4, e.transformadorId());
        ps.setString(5, e.codigo());
        ps.setBoolean(6, e.desconocido());
        ps.setString(7, e.categoria());
        ps.setString(8, e.prioridad());
        ps.setString(9, e.estadoResultante());
        ps.setString(10, e.cuadrillaId());
        ps.setString(11, e.referenciaExterna());
        ps.setTimestamp(12, Timestamp.from(e.ocurridoEn()));
    }
}
