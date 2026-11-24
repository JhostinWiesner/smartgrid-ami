package co.edu.smartgrid.comun.balance;

import java.math.BigDecimal;

/** Clasificación de pérdidas (ADR 0007). Los textos son exactos. */
public final class ClasificacionPerdidas {

    public static final String ALTO_RIESGO = "ALTO RIESGO (Pérdidas no técnicas / Fraude severo)";
    public static final String NORMAL = "NORMAL (Pérdidas técnicas operativas)";
    public static final BigDecimal UMBRAL_PORCENTAJE = BigDecimal.TEN;

    private ClasificacionPerdidas() { }

    /** %Pérdida &gt; 10 → ALTO RIESGO; en otro caso NORMAL (10.00 exacto es NORMAL). */
    public static String clasificar(BigDecimal porcentaje) {
        return porcentaje.compareTo(UMBRAL_PORCENTAJE) > 0 ? ALTO_RIESGO : NORMAL;
    }

    public static boolean esAltoRiesgo(String clasificacion) {
        return ALTO_RIESGO.equals(clasificacion);
    }
}
