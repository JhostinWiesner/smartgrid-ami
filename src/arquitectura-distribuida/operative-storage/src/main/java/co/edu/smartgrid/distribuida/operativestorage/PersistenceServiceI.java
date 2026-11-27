package co.edu.smartgrid.distribuida.operativestorage;

import co.edu.smartgrid.comun.energia.Potencia;
import com.zeroc.Ice.Current;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import smartgrid.persistence.ElementStateRecord;
import smartgrid.persistence.EventRecord;
import smartgrid.persistence.PersistenceService;
import smartgrid.persistence.ReadingRecord;
import smartgrid.persistence.StateChangeRecord;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * Servant Ice de {@code PersistenceAPI} en el nodo {@code OperativeStorage}: encapsula las operaciones JDBC sobre
 * PostgreSQL ({@code operacion}).
 */
@Service
public class PersistenceServiceI implements PersistenceService {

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

    public PersistenceServiceI(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String[] insertNewReadings(String batchId, String receivedAt, ReadingRecord[] readings, Current current) {
        if (readings == null || readings.length == 0) {
            return new String[0];
        }
        int n = readings.length;
        UUID loteUuid = UUID.fromString(batchId);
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
            ReadingRecord r = readings[i];
            ids[i] = UUID.fromString(r.id);
            dispositivos[i] = r.meterId;
            transformadores[i] = r.transformerId;
            ts[i] = r.timestamp;
            voltajes[i] = BigDecimal.valueOf(r.voltageRms);
            potencias[i] = (int) Potencia.vatios(BigDecimal.valueOf(r.activePowerKw));
            energias[i] = BigDecimal.valueOf(r.accumulatedEnergyKwh);
            codigos[i] = r.eventCode;
            emitidos[i] = r.emittedAt;
        }
        List<String> inserted = jdbc.execute((ConnectionCallback<List<String>>) con -> {
            try (PreparedStatement ps = con.prepareStatement(INSERT_LECTURAS)) {
                ps.setObject(1, loteUuid);
                ps.setString(2, receivedAt);
                ps.setArray(3, con.createArrayOf("uuid", ids));
                ps.setArray(4, con.createArrayOf("text", dispositivos));
                ps.setArray(5, con.createArrayOf("text", transformadores));
                ps.setArray(6, con.createArrayOf("text", ts));
                ps.setArray(7, con.createArrayOf("numeric", voltajes));
                ps.setArray(8, con.createArrayOf("int4", potencias));
                ps.setArray(9, con.createArrayOf("numeric", energias));
                ps.setArray(10, con.createArrayOf("text", codigos));
                ps.setArray(11, con.createArrayOf("text", emitidos));
                List<String> out = new ArrayList<>();
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(rs.getObject(1, UUID.class).toString());
                    }
                }
                return out;
            }
        });
        return inserted != null ? inserted.toArray(new String[0]) : new String[0];
    }

    @Override
    public void insertEvents(EventRecord[] events, Current current) {
        if (events == null || events.length == 0) {
            return;
        }
        jdbc.batchUpdate(INSERT_EVENTO, Arrays.asList(events), 500, PersistenceServiceI::setEventParams);
    }

    @Override
    public boolean insertEventIfNew(EventRecord event, Current current) {
        return jdbc.update(INSERT_EVENTO, ps -> setEventParams(ps, event)) > 0;
    }

    @Override
    public void saveStates(ElementStateRecord[] states, Current current) {
        if (states == null || states.length == 0) {
            return;
        }
        jdbc.batchUpdate("""
                INSERT INTO operacion.estado_actual (tipo_elemento, elemento_id, estado, estado_persistente, desde)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (tipo_elemento, elemento_id) DO UPDATE SET estado = EXCLUDED.estado,
                    estado_persistente = EXCLUDED.estado_persistente, desde = EXCLUDED.desde,
                    actualizado_en = clock_timestamp()
                """, Arrays.asList(states), 500, (ps, s) -> {
            ps.setString(1, s.elementType);
            ps.setString(2, s.elementId);
            ps.setString(3, s.state);
            ps.setString(4, s.persistentState);
            ps.setTimestamp(5, Timestamp.from(Instant.parse(s.since)));
        });
    }

    @Override
    public void recordStateChanges(StateChangeRecord[] changes, Current current) {
        if (changes == null || changes.length == 0) {
            return;
        }
        jdbc.batchUpdate("""
                INSERT INTO operacion.cambio_estado (tipo_elemento, elemento_id, estado_anterior, estado_nuevo,
                                                     causa_id, ocurrido_en)
                VALUES (?, ?, ?, ?, ?, ?)
                """, Arrays.asList(changes), 500, (ps, c) -> {
            ps.setString(1, c.elementType);
            ps.setString(2, c.elementId);
            ps.setString(3, c.previousState);
            ps.setString(4, c.newState);
            ps.setObject(5, UUID.fromString(c.causeId));
            ps.setTimestamp(6, Timestamp.from(Instant.parse(c.occurredAt)));
        });
    }

    @Override
    public ElementStateRecord[] loadAllStates(Current current) {
        List<ElementStateRecord> list = jdbc.query(
                "SELECT tipo_elemento, elemento_id, estado, estado_persistente, desde FROM operacion.estado_actual",
                (rs, n) -> new ElementStateRecord(
                        rs.getString("tipo_elemento"),
                        rs.getString("elemento_id"),
                        rs.getString("estado"),
                        rs.getString("estado_persistente"),
                        rs.getTimestamp("desde").toInstant().toString()));
        return list.toArray(new ElementStateRecord[0]);
    }

    private static void setEventParams(PreparedStatement ps, EventRecord e) throws SQLException {
        ps.setObject(1, UUID.fromString(e.eventId));
        ps.setString(2, e.origin);
        ps.setString(3, blankToNull(e.deviceId));
        ps.setString(4, e.transformerId);
        ps.setString(5, e.code);
        ps.setBoolean(6, e.unknownCode);
        ps.setString(7, blankToNull(e.category));
        ps.setString(8, blankToNull(e.priority));
        ps.setString(9, e.resultingState);
        ps.setString(10, blankToNull(e.crewId));
        ps.setString(11, blankToNull(e.externalRef));
        ps.setTimestamp(12, Timestamp.from(Instant.parse(e.occurredAt)));
    }

    private static String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s;
    }
}
