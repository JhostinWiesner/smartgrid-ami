package co.edu.smartgrid.comun.balance;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;

/**
 * Balance energético mensual de un transformador (R7). {@code porcentajePerdidas} con 2 decimales.
 * Si {@code calidad} es SIN_DATOS_MACROMEDIDOR, {@code perdidasKwh}, {@code porcentajePerdidas} y
 * {@code clasificacion} son nulos (no definidos).
 */
public record BalanceTransformador(YearMonth mes, String transformadorId, String circuitoId,
                                   BigDecimal inyectadaKwh, BigDecimal registradaKwh, BigDecimal perdidasKwh,
                                   BigDecimal porcentajePerdidas, String clasificacion, CalidadDatos calidad,
                                   List<String> dispositivosSinDatos) {

    public BalanceTransformador {
        dispositivosSinDatos = List.copyOf(dispositivosSinDatos);
    }

    /** Balance con datos completos. */
    public BalanceTransformador(YearMonth mes, String transformadorId, String circuitoId, BigDecimal inyectadaKwh,
                                BigDecimal registradaKwh, BigDecimal perdidasKwh, BigDecimal porcentajePerdidas,
                                String clasificacion) {
        this(mes, transformadorId, circuitoId, inyectadaKwh, registradaKwh, perdidasKwh, porcentajePerdidas,
                clasificacion, CalidadDatos.COMPLETO, List.of());
    }
}
