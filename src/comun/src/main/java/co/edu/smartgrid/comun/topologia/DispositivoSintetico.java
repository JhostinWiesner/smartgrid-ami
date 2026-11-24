package co.edu.smartgrid.comun.topologia;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Medidores sintéticos del factor k de escala (ADR 0012). Su id es {@code SYN-<transformador>-<n>}
 * (p. ej. {@code SYN-T-101-0007}): se distinguen de los reales, quedan asociados a un transformador
 * existente y se pueden filtrar. No están en la topología ni entran al balance.
 */
public final class DispositivoSintetico {

    public static final String PREFIJO = "SYN-";
    private static final Pattern PATRON = Pattern.compile("^SYN-(T-\\d+)-(\\d{4,})$");

    private DispositivoSintetico() { }

    public static String id(String transformadorId, int numero) {
        return String.format("%s%s-%04d", PREFIJO, transformadorId, numero);
    }

    public static boolean esSintetico(String id) {
        return id != null && PATRON.matcher(id).matches();
    }

    /** Transformador al que está asociado el sintético, si el id tiene el formato correcto. */
    public static Optional<String> transformadorDe(String id) {
        if (id == null) {
            return Optional.empty();
        }
        Matcher m = PATRON.matcher(id);
        return m.matches() ? Optional.of(m.group(1)) : Optional.empty();
    }
}
