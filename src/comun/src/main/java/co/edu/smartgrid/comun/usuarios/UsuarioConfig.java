package co.edu.smartgrid.comun.usuarios;

/**
 * Usuario de la carga inicial ({@code config/usuarios.csv}). {@code clave} es la contraseña de DESARROLLO en claro:
 * el backend la guarda con hash y nunca debe usarse en producción. {@code operadorId} enlaza al operador del catálogo
 * (solo rol OPERADOR; nulo en los demás).
 */
public record UsuarioConfig(String usuarioId, String nombre, Rol rol, String clave, String operadorId) {
}
