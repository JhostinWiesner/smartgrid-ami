package co.edu.smartgrid.comun.modelo;

/**
 * Estados de R4. El orden de severidad no está aquí: se define en la configuración
 * ({@code severidad-estados.csv}, ADR 0008).
 */
public enum EstadoOperativo {
    NORMAL,
    ADVERTENCIA,
    CORTE,
    SOSPECHA_FRAUDE
}
