package co.edu.smartgrid.comun.estado;

import co.edu.smartgrid.comun.modelo.EstadoOperativo;

import java.time.Instant;

/**
 * Estado de un dispositivo en dos capas (ADR 0008, «Retención»):
 * <ul>
 *   <li>{@code vigente}: estado transitorio o hasta restablecimiento (ADVERTENCIA o CORTE); se limpia con la
 *       siguiente transmisión del dispositivo.</li>
 *   <li>{@code persistente}: estado que se mantiene hasta reiniciar la operación (SOSPECHA_FRAUDE).</li>
 * </ul>
 * El estado efectivo es el más severo de las dos capas ({@link ReglasEstado#efectivo}). {@code vigenteDesde} es el
 * instante del último evento aplicado a la capa vigente; sirve para ignorar eventos que llegan fuera de orden.
 */
public record EstadoDispositivo(EstadoOperativo vigente, EstadoOperativo persistente, Instant vigenteDesde) {

    /** Dispositivo sin eventos: NORMAL en ambas capas. */
    public static final EstadoDispositivo NORMAL =
            new EstadoDispositivo(EstadoOperativo.NORMAL, EstadoOperativo.NORMAL, null);

    /**
     * Reconstruye las dos capas desde lo que guarda la base ({@code estado} efectivo, {@code estado_persistente},
     * {@code desde}). Si el efectivo es más severo que el persistente, la diferencia es la capa vigente; si no, la
     * capa vigente no influye en el estado efectivo y se toma NORMAL.
     */
    public static EstadoDispositivo reconstruir(EstadoOperativo efectivo, EstadoOperativo persistente, Instant desde,
                                                ReglasEstado reglas) {
        EstadoOperativo vigente = reglas.severidad(efectivo) > reglas.severidad(persistente)
                ? efectivo : EstadoOperativo.NORMAL;
        return new EstadoDispositivo(vigente, persistente, desde);
    }
}
