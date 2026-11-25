package co.edu.smartgrid.monolito.persistencia;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** PersistenceAPI: eventos de tiempo real ({@code operacion.evento}): códigos distintos de NORMAL y reportes de campo. */
@Repository
public class EventoRepository {

    /** Fila de {@code operacion.evento}; {@code origen} es DATAGRAMA o REPORTE_CAMPO. */
    public record FilaEvento(UUID eventoId, String origen, String dispositivoId, String transformadorId, String codigo,
                             boolean desconocido, String categoria, String prioridad, String estadoResultante,
                             String cuadrillaId, String referenciaExterna, Instant ocurridoEn) { }

    private static final String INSERTAR = """
            INSERT INTO operacion.evento (evento_id, origen, dispositivo_id, transformador_id, codigo, desconocido,
                                          categoria, prioridad, estado_resultante, cuadrilla_id, referencia_externa,
                                          ocurrido_en)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (evento_id) DO NOTHING
            """;

    private final JdbcTemplate jdbc;

    public EventoRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insertar(List<FilaEvento> eventos) {
        if (!eventos.isEmpty()) {
            jdbc.batchUpdate(INSERTAR, eventos, 500, (ps, e) -> poner(ps, e));
        }
    }

    /** @return true si el evento era nuevo; false si ya existía (reporte duplicado) */
    public boolean insertarSiNuevo(FilaEvento e) {
        return jdbc.update(INSERTAR, ps -> poner(ps, e)) > 0;
    }

    private static void poner(java.sql.PreparedStatement ps, FilaEvento e) throws java.sql.SQLException {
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
