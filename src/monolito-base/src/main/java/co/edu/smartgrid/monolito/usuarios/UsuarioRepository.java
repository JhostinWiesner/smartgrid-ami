package co.edu.smartgrid.monolito.usuarios;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** OrganizationDB: usuarios del COD (esquema {@code organizacion}). */
@Repository
public class UsuarioRepository {

    /** Fila de {@code organizacion.usuario}; {@code operadorId} sale del catálogo (puede ser nulo). */
    public record Fila(String usuarioId, String nombre, String rol, String hashClave, boolean activo,
                       String operadorId) { }

    private final JdbcTemplate jdbc;

    public UsuarioRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final String SELECT = """
            SELECT u.usuario_id, u.nombre, u.rol, u.hash_clave, u.activo, o.operador_id
              FROM organizacion.usuario u LEFT JOIN catalogo.operador o ON o.usuario_id = u.usuario_id
            """;

    private static Fila fila(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Fila(rs.getString("usuario_id"), rs.getString("nombre"), rs.getString("rol"),
                rs.getString("hash_clave"), rs.getBoolean("activo"), rs.getString("operador_id"));
    }

    public Set<String> ids() {
        return new HashSet<>(jdbc.queryForList("SELECT usuario_id FROM organizacion.usuario", String.class));
    }

    public List<Fila> listar() {
        return jdbc.query(SELECT + " ORDER BY u.rol, u.usuario_id", UsuarioRepository::fila);
    }

    public Optional<Fila> buscar(String usuarioId) {
        return jdbc.query(SELECT + " WHERE u.usuario_id = ?", UsuarioRepository::fila, usuarioId).stream().findFirst();
    }

    public void insertar(String usuarioId, String nombre, String rol, String hashClave) {
        jdbc.update("INSERT INTO organizacion.usuario (usuario_id, nombre, rol, hash_clave) VALUES (?, ?, ?, ?)",
                usuarioId, nombre, rol, hashClave);
    }

    /** Actualiza nombre y rol de un usuario existente; no toca la contraseña ni el estado activo. */
    public void actualizarDatos(String usuarioId, String nombre, String rol) {
        jdbc.update("UPDATE organizacion.usuario SET nombre = ?, rol = ? WHERE usuario_id = ?", nombre, rol, usuarioId);
    }

    public void actualizarActivo(String usuarioId, boolean activo) {
        jdbc.update("UPDATE organizacion.usuario SET activo = ? WHERE usuario_id = ?", activo, usuarioId);
    }

    public void actualizarClave(String usuarioId, String hashClave) {
        jdbc.update("UPDATE organizacion.usuario SET hash_clave = ? WHERE usuario_id = ?", hashClave, usuarioId);
    }
}
