package co.edu.smartgrid.monolito.persistencia;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** PersistenceAPI: operadores y sus circuitos asignados (esquema {@code catalogo}). */
@Repository
public class AsignacionRepository {

    /** Operador con su usuario de sesión (puede ser nulo) y los circuitos que tiene asignados. */
    public record OperadorConCircuitos(String operadorId, String nombre, String usuarioId, List<String> circuitos) { }

    private final JdbcTemplate jdbc;

    public AsignacionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Circuitos asignados al operador que usa este usuario de sesión (vacío si no es operador). */
    public List<String> circuitosDeUsuario(String usuarioId) {
        return jdbc.queryForList("""
                SELECT a.circuito_id FROM catalogo.asignacion a JOIN catalogo.operador o USING (operador_id)
                 WHERE o.usuario_id = ? ORDER BY a.circuito_id
                """, String.class, usuarioId);
    }

    public List<OperadorConCircuitos> operadores() {
        Map<String, OperadorConCircuitos> porId = new LinkedHashMap<>();
        jdbc.query("""
                SELECT o.operador_id, o.nombre, o.usuario_id, a.circuito_id
                  FROM catalogo.operador o LEFT JOIN catalogo.asignacion a USING (operador_id)
                 ORDER BY o.operador_id, a.circuito_id
                """, rs -> {
            OperadorConCircuitos o = porId.computeIfAbsent(rs.getString("operador_id"), id -> {
                try {
                    return new OperadorConCircuitos(id, rs.getString("nombre"), rs.getString("usuario_id"),
                            new ArrayList<>());
                } catch (java.sql.SQLException e) {
                    throw new IllegalStateException(e);
                }
            });
            if (rs.getString("circuito_id") != null) {
                o.circuitos().add(rs.getString("circuito_id"));
            }
        });
        return List.copyOf(porId.values());
    }

    public List<String> circuitos() {
        return jdbc.queryForList("SELECT circuito_id FROM catalogo.circuito ORDER BY circuito_id", String.class);
    }

    public boolean existeOperador(String operadorId) {
        return jdbc.queryForObject("SELECT count(*) FROM catalogo.operador WHERE operador_id = ?", Long.class,
                operadorId) > 0;
    }

    public boolean existeCircuito(String circuitoId) {
        return jdbc.queryForObject("SELECT count(*) FROM catalogo.circuito WHERE circuito_id = ?", Long.class,
                circuitoId) > 0;
    }

    public void asignar(String operadorId, String circuitoId) {
        jdbc.update("INSERT INTO catalogo.asignacion (operador_id, circuito_id) VALUES (?, ?) "
                + "ON CONFLICT (operador_id, circuito_id) DO NOTHING", operadorId, circuitoId);
    }

    public void quitar(String operadorId, String circuitoId) {
        jdbc.update("DELETE FROM catalogo.asignacion WHERE operador_id = ? AND circuito_id = ?", operadorId, circuitoId);
    }

    /** Operadores del catálogo que aún no tienen usuario de sesión. */
    public List<String> operadoresSinUsuario() {
        return jdbc.queryForList("SELECT operador_id FROM catalogo.operador WHERE usuario_id IS NULL "
                + "ORDER BY operador_id", String.class);
    }

    public void vincularUsuario(String operadorId, String usuarioId) {
        jdbc.update("UPDATE catalogo.operador SET usuario_id = ? WHERE operador_id = ?", usuarioId, operadorId);
    }
}
