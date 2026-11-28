package co.edu.smartgrid.comun.estado;

import co.edu.smartgrid.comun.modelo.EstadoOperativo;
import co.edu.smartgrid.comun.modelo.Retencion;

import java.util.Optional;

/**
 * Resultado de interpretar un código de evento con la configuración.
 *
 * @param codigoRegistrado el código recibido, o {@code CODIGO_DESCONOCIDO} si no está configurado
 * @param estado           efecto sobre el estado; vacío si el código es desconocido (no cambia el estado)
 * @param desconocido      true si el código no está en la configuración (el backend debe contarlo)
 * @param prioridad        prioridad configurada; para un código desconocido, "Media"; vacía para NORMAL
 * @param categoria        categoría configurada (TECNICO, FRAUDE); vacía para NORMAL y desconocidos
 * @param retencion        cuánto dura el estado que produce; vacía para NORMAL y desconocidos
 * @param rutaPrioritaria  true si el código debe viajar por la ruta prioritaria del transporte (en la arquitectura
 *                         distribuida, el tópico {@code eventos-criticos}); configurable, false si no se indica
 */
public record InterpretacionEvento(String codigoRegistrado, Optional<EstadoOperativo> estado, boolean desconocido,
                                   Optional<String> prioridad, Optional<String> categoria,
                                   Optional<Retencion> retencion, boolean rutaPrioritaria) {
}
