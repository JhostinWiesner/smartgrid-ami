package co.edu.smartgrid.comun.energia;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Conversión exacta de potencia a vatios enteros (ADR 0006): la misma regla en el acumulador y en la precarga. */
public final class Potencia {

    private Potencia() { }

    /**
     * kW → W: {@code kW × 1000} redondeado HALF_UP (alejándose de cero), sin pasar por {@code double}. Es lo que hace
     * {@link AcumuladorPotencia#agregar(Lectura)}, pero sin crear objetos: sirve para recorrer cientos de millones
     * de líneas. Acepta un decimal plano con signo opcional ({@code 0.818}, {@code 12}, {@code -0.5}).
     *
     * @throws NumberFormatException si el texto no es un decimal plano
     */
    public static long vatios(CharSequence kw) {
        int n = kw.length();
        int i = 0;
        boolean negativo = false;
        if (n > 0 && (kw.charAt(0) == '-' || kw.charAt(0) == '+')) {
            negativo = kw.charAt(0) == '-';
            i = 1;
        }
        long entero = 0;
        int digitos = 0;
        for (; i < n && kw.charAt(i) != '.'; i++) {
            entero = entero * 10 + digito(kw, i);
            digitos++;
        }
        long milesimas = 0;
        int decimales = 0;
        boolean redondearArriba = false;
        if (i < n) {   // hay punto
            for (i++; i < n; i++) {
                int d = digito(kw, i);
                digitos++;
                if (decimales < 3) {
                    milesimas = milesimas * 10 + d;
                    decimales++;
                } else if (decimales == 3) {
                    redondearArriba = d >= 5;   // HALF_UP: basta el primer decimal descartado
                    decimales++;
                }
            }
        }
        if (digitos == 0) {
            throw new NumberFormatException("Potencia vacía o sin dígitos: '" + kw + "'");
        }
        for (int c = Math.min(decimales, 3); c < 3; c++) {
            milesimas *= 10;
        }
        long w = entero * 1000 + milesimas + (redondearArriba ? 1 : 0);
        return negativo ? -w : w;
    }

    /** Igual que {@link #vatios(CharSequence)} para un {@code BigDecimal}. */
    public static long vatios(BigDecimal kw) {
        return kw.multiply(BigDecimal.valueOf(1000)).setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    private static int digito(CharSequence s, int i) {
        char c = s.charAt(i);
        if (c < '0' || c > '9') {
            throw new NumberFormatException("Potencia no válida: '" + s + "'");
        }
        return c - '0';
    }
}
