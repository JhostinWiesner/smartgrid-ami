package co.edu.smartgrid.monolito.persistencia;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** PersistenceAPI: estado vigente ({@code operacion.estado_actual}) e historial ({@code operacion.cambio_estado}). */
@Repository
public class EstadoRepository {

    public static final String DISPOSITIVO = "DISPOSITIVO";
    public static final String TRANSFORMADOR = "TRANSFORMADOR";
    public static final String CIRCUITO = "CIRCUITO";

    /** Fila de {@code estado_actual}; {@code persistente} es la capa persistente (solo dispositivos). */
    public record FilaEstado(String tipo, String id, String estado, String persistente, Instant desde) { }

    /** Fila de {@code cambio_estado}. */
    public record FilaCambio(String tipo, String id, String anterior, String nuevo, UUID causaId, Instant ocurridoEn) { }

    private final JdbcTemplate jdbc;

    public EstadoRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<FilaEstado> todos() {
        return jdbc.query("SELECT tipo_elemento, elemento_id, estado, estado_persistente, desde "
                + "FROM operacion.estado_actual", (rs, n) -> new FilaEstado(rs.getString("tipo_elemento"),
                rs.getString("elemento_id"), rs.getString("estado"), rs.getString("estado_persistente"),
                rs.getTimestamp("desde").toInstant()));
    }

    /** Upsert: se escribe solo cuando el estado cambia. */
    public void guardar(List<FilaEstado> filas) {
        if (filas.isEmpty()) {
            return;
        }
        jdbc.batchUpdate("""
                INSERT INTO operacion.estado_actual (tipo_elemento, elemento_id, estado, estado_persistente, desde)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (tipo_elemento, elemento_id) DO UPDATE SET estado = EXCLUDED.estado,
                    estado_persistente = EXCLUDED.estado_persistente, desde = EXCLUDED.desde,
                    actualizado_en = clock_timestamp()
                """, filas, 500, (ps, f) -> {
            ps.setString(1, f.tipo());
            ps.setString(2, f.id());
            ps.setString(3, f.estado());
            ps.setString(4, f.persistente());
            ps.setTimestamp(5, Timestamp.from(f.desde()));
        });
    }

    public void registrarCambios(List<FilaCambio> cambios) {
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
}
