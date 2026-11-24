package co.edu.smartgrid.comun.balance;

import java.math.BigDecimal;
import java.time.YearMonth;

/**
 * Balance mensual de un circuito = suma de los balances de sus transformadores con macromedidor válido.
 * {@code incompleto} es true si algún transformador quedó fuera (sin datos del macromedidor) o se calculó
 * con medidores faltantes. Si ningún transformador es utilizable, porcentaje y clasificación son nulos.
 */
public record BalanceCircuito(YearMonth mes, String circuitoId, BigDecimal inyectadaKwh,
                              BigDecimal registradaKwh, BigDecimal perdidasKwh, BigDecimal porcentajePerdidas,
                              String clasificacion, boolean incompleto) {
}
