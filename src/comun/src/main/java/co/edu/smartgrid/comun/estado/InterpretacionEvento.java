package co.edu.smartgrid.comun.estado;

import co.edu.smartgrid.comun.modelo.EstadoOperativo;

import java.util.Optional;

/**
 * Resultado de interpretar un código de evento con la configuración.
 *
 * @param codigoRegistrado el código recibido, o {@code CODIGO_DESCONOCIDO} si no está configurado
 * @param estado           efecto sobre el estado; vacío si el código es desconocido (no cambia el estado)
 * @param desconocido      true si el código no está en la configuración (el backend debe contarlo)
 * @param prioridad        prioridad asignada (solo para códigos desconocidos: "Media")
 */
public record InterpretacionEvento(String codigoRegistrado, Optional<EstadoOperativo> estado, boolean desconocido,
                                   Optional<String> prioridad) {
}
