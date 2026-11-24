package co.edu.smartgrid.comun.energia;

import java.math.BigDecimal;
import java.time.Instant;

/** Lectura de telemetría para el cálculo de energía: potencia activa y acumulado de un dispositivo (UTC). */
public record Lectura(String dispositivoId, String transformadorId, Instant timestamp,
                      BigDecimal potenciaActivaKw, BigDecimal energiaAcumuladaKwh) {
}
