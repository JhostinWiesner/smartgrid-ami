package co.edu.smartgrid.comun.energia;

import java.time.YearMonth;

/**
 * Suma mensual exacta de la potencia activa de un dispositivo, en vatios enteros, y número de lecturas.
 * Es la base del cálculo de energía (ADR 0006).
 */
public record PotenciaMensual(String dispositivoId, String transformadorId, YearMonth mes, long sumaPotenciaW,
                              int lecturas) {
}
