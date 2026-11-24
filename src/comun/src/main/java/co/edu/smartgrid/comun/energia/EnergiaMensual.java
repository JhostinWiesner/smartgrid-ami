package co.edu.smartgrid.comun.energia;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Energía mensual (ADR 0006): kWh = Σ potencia_activa_kw × intervalo (30 s) de todas las lecturas del mes
 * = Σ W / 120000. La suma se hace en vatios enteros y se convierte una sola vez al final, con HALF_UP a
 * 2 decimales.
 */
public final class EnergiaMensual {

    /** Intervalo real del dataset. */
    public static final int INTERVALO_SEGUNDOS = 30;

    private EnergiaMensual() { }

    public static BigDecimal kwh(long sumaPotenciaW) {
        return kwh(sumaPotenciaW, INTERVALO_SEGUNDOS);
    }

    /** kWh = Σ W × intervalo(s) / 3 600 000. */
    public static BigDecimal kwh(long sumaPotenciaW, int intervaloSegundos) {
        return BigDecimal.valueOf(sumaPotenciaW).multiply(BigDecimal.valueOf(intervaloSegundos))
                .divide(BigDecimal.valueOf(3_600_000L), 2, RoundingMode.HALF_UP);
    }
}
