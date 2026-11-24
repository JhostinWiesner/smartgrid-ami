package co.edu.smartgrid.simulador.escenario;

/**
 * Condición que el escenario impone a un dispositivo en un instante: código de evento a emitir, factores sobre
 * potencia y voltaje, o silencio (sin energía: no emite).
 */
public record Condicion(String codigo, double factorPotencia, double factorVoltaje, boolean silencio) {

    public static final Condicion NORMAL = new Condicion("NORMAL", 1.0, 1.0, false);
    public static final Condicion SILENCIO = new Condicion("SILENCIO", 1.0, 1.0, true);

    public boolean esNormal() {
        return this == NORMAL;
    }
}
