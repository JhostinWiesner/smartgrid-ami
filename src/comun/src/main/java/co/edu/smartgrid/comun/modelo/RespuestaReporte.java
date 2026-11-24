package co.edu.smartgrid.comun.modelo;

import java.util.UUID;

/**
 * Respuesta de POST /api/v1/reportes-campo. {@code resultado} es ACEPTADO, DUPLICADO o RECHAZADO;
 * {@code motivo} solo si es RECHAZADO.
 */
public record RespuestaReporte(UUID id, String resultado, String motivo) {
}
