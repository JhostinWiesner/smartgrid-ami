package co.edu.smartgrid.comun.modelo;

import java.util.Optional;

/**
 * Cuánto dura un estado no normal de un dispositivo (ADR 0008, «Retención»).
 * <ul>
 *   <li>{@link #TRANSITORIO} (ADVERTENCIA): la siguiente lectura NORMAL del dispositivo lo limpia.</li>
 *   <li>{@link #HASTA_RESTABLECIMIENTO} (CORTE): termina cuando el dispositivo vuelve a transmitir.</li>
 *   <li>{@link #PERSISTENTE} (SOSPECHA_FRAUDE): se mantiene hasta que se reinicie la operación (la normalización
 *       de alarmas está fuera de alcance).</li>
 * </ul>
 */
public enum Retencion {
    TRANSITORIO,
    HASTA_RESTABLECIMIENTO,
    PERSISTENTE;

    /** Retención por defecto de un estado cuando la configuración no la indica; NORMAL no tiene. */
    public static Optional<Retencion> deEstado(EstadoOperativo estado) {
        return switch (estado) {
            case NORMAL -> Optional.empty();
            case ADVERTENCIA -> Optional.of(TRANSITORIO);
            case CORTE -> Optional.of(HASTA_RESTABLECIMIENTO);
            case SOSPECHA_FRAUDE -> Optional.of(PERSISTENTE);
        };
    }
}
