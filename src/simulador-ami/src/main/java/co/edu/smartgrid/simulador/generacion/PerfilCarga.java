package co.edu.smartgrid.simulador.generacion;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.SplittableRandom;

/**
 * Modelo de carga plausible por tipo de usuario (valores calibrados con las muestras del dataset):
 * Residencial ≈ 0.7 kW, Comercial ≈ 1.05 kW, Industrial ≈ 12.6 kW (208 V); resto a 120 V. Perfil diario
 * (coseno) con ruido de ±10 %. La hora se toma del timestamp tal como está (UTC, ADR 0005).
 */
public final class PerfilCarga {

    private PerfilCarga() { }

    /** Potencia activa en vatios enteros (mínimo 30 W). */
    public static long potenciaW(String tipoUsuario, Instant ts, SplittableRandom rnd) {
        double hora = ts.atZone(ZoneOffset.UTC).getHour() + ts.atZone(ZoneOffset.UTC).getMinute() / 60.0;
        double mediaKw;
        double perfil;
        switch (tipoUsuario == null ? "" : tipoUsuario) {
            case "Comercial" -> {
                mediaKw = 1.05;
                perfil = 1 + 0.5 * Math.cos(2 * Math.PI * (hora - 14) / 24);
            }
            case "Industrial" -> {
                mediaKw = 12.6;
                perfil = 1 + 0.15 * Math.cos(2 * Math.PI * (hora - 13) / 24);
            }
            default -> {
                mediaKw = 0.68;
                perfil = 1 + 0.5 * Math.cos(2 * Math.PI * (hora - 20) / 24);
            }
        }
        double ruido = 1 + (rnd.nextDouble() - 0.5) * 0.2;
        return Math.max(30, Math.round(mediaKw * 1000 * perfil * ruido));
    }

    /** Voltaje RMS con 1 decimal: 120 V (208 V industrial) ± 3 %. */
    public static BigDecimal voltaje(String tipoUsuario, SplittableRandom rnd) {
        double nominal = "Industrial".equals(tipoUsuario) ? 208.0 : 120.0;
        return BigDecimal.valueOf(Math.round(nominal * (1 + (rnd.nextDouble() - 0.5) * 0.06) * 10)).movePointLeft(1);
    }

    /** Acumulado inicial plausible, con 2 decimales. */
    public static BigDecimal acumuladoInicial(SplittableRandom rnd) {
        return BigDecimal.valueOf(100_000 + rnd.nextInt(900_000)).movePointLeft(2).add(BigDecimal.valueOf(1000));
    }
}
