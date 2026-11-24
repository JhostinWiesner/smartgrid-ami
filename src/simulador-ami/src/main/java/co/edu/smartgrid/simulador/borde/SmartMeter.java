package co.edu.smartgrid.simulador.borde;

import co.edu.smartgrid.simulador.escenario.Condicion;
import co.edu.smartgrid.simulador.generacion.Ids;
import co.edu.smartgrid.simulador.generacion.PerfilCarga;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.SplittableRandom;

/**
 * Nodo de borde SmartMeter: genera las lecturas de un medidor. No envía nada: las lecturas las recoge el
 * {@link Macrometer} de su transformador (los medidores nunca hablan directo con la ingesta).
 *
 * <p>Coherencia energética (ADR 0006): el acumulado emitido es la integral exacta de la potencia emitida,
 * {@code inicial + ΣW × intervalo / 3 600 000}; se acumulan vatios-segundo enteros y solo se redondea el valor
 * emitido (3 decimales), nunca los incrementos.
 */
public final class SmartMeter {

    /**
     * Una medición. {@code potenciaRealW} es el consumo físico; {@code potenciaRegistradaW} lo que el medidor
     * reporta (menor si hay fraude). El acumulado corresponde a la potencia registrada.
     */
    public record Medicion(String dispositivoId, long potenciaRealW, long potenciaRegistradaW, BigDecimal voltajeRms,
                           BigDecimal energiaAcumuladaKwh, String codigoEvento) {

        public BigDecimal potenciaActivaKw() {
            return BigDecimal.valueOf(potenciaRegistradaW).movePointLeft(3);
        }
    }

    private static final BigDecimal WS_POR_KWH = BigDecimal.valueOf(3_600_000L);

    private final String id;
    private final String transformadorId;
    private final String circuitoId;
    private final String tipoUsuario;
    private final boolean sintetico;
    private final double fraccionNoRegistrada;
    private final SplittableRandom rnd;
    private final BigDecimal acumuladoInicialKwh;
    private long sumaVatiosSegundo;

    public SmartMeter(String id, String transformadorId, String circuitoId, String tipoUsuario, boolean sintetico,
                      long semilla, double fraccionNoRegistrada) {
        this.id = id;
        this.transformadorId = transformadorId;
        this.circuitoId = circuitoId;
        this.tipoUsuario = tipoUsuario;
        this.sintetico = sintetico;
        this.fraccionNoRegistrada = fraccionNoRegistrada;
        this.rnd = Ids.aleatorio(semilla, id);
        this.acumuladoInicialKwh = PerfilCarga.acumuladoInicial(rnd);
    }

    public String id() {
        return id;
    }

    public String transformadorId() {
        return transformadorId;
    }

    public String circuitoId() {
        return circuitoId;
    }

    public boolean sintetico() {
        return sintetico;
    }

    public BigDecimal acumuladoInicialKwh() {
        return acumuladoInicialKwh;
    }

    /** Σ potencia registrada × intervalo, en vatios-segundo (exacto). */
    public long sumaVatiosSegundo() {
        return sumaVatiosSegundo;
    }

    /** Mide un intervalo y avanza el acumulado. No debe llamarse si el dispositivo está en silencio. */
    public Medicion medir(Instant ts, int intervaloSeg, Condicion condicion) {
        long real = Math.round(PerfilCarga.potenciaW(tipoUsuario, ts, rnd) * condicion.factorPotencia());
        long registrada = fraccionNoRegistrada > 0 ? Math.round(real * (1 - fraccionNoRegistrada)) : real;
        BigDecimal voltaje = PerfilCarga.voltaje(tipoUsuario, rnd);
        if (condicion.factorVoltaje() != 1.0) {
            voltaje = voltaje.multiply(BigDecimal.valueOf(condicion.factorVoltaje())).setScale(1, RoundingMode.HALF_UP);
        }
        sumaVatiosSegundo += registrada * intervaloSeg;
        return new Medicion(id, real, registrada, voltaje, acumulado(sumaVatiosSegundo), condicion.codigo());
    }

    /** Acumulado emitido para una suma exacta de vatios-segundo. */
    BigDecimal acumulado(long vatiosSegundo) {
        return acumuladoInicialKwh.add(BigDecimal.valueOf(vatiosSegundo).divide(WS_POR_KWH, 3, RoundingMode.HALF_UP));
    }
}
