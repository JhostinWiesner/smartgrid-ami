package co.edu.smartgrid.comun.usuarios;

/** Roles fijos del COD (sin editor de permisos). */
public enum Rol {
    /** Ve toda la red, lanza el análisis y gestiona usuarios y asignaciones. */
    ADMINISTRADOR,
    /** Ve solo los circuitos que tiene asignados. */
    OPERADOR,
    /** Consulta los resultados del análisis de pérdidas (R7). */
    ANALISTA_PERDIDAS
}
