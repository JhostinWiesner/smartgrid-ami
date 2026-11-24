package co.edu.smartgrid.simulador.borde;

/** Backoff exponencial: {@code inicial × 2^(intento-1)}, con tope. */
public record PoliticaReintento(long inicialMs, long maximoMs) {

    public long retardoMs(int intento) {
        long r = inicialMs;
        for (int i = 1; i < intento && r < maximoMs; i++) {
            r *= 2;
        }
        return Math.min(r, maximoMs);
    }
}
