package co.edu.smartgrid.simulador.borde;

import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.simulador.escenario.Condicion;
import co.edu.smartgrid.simulador.escenario.Escenario;
import co.edu.smartgrid.simulador.generacion.Ids;
import co.edu.smartgrid.simulador.generacion.PerfilCarga;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/**
 * Nodo de borde Macrometer: genera las lecturas del macromedidor y concentra las de los medidores de su
 * transformador. El macromedidor mide el consumo físico real de los medidores reales más ~3.3 % de pérdidas
 * técnicas; si algún medidor registra de menos (fraude), esa diferencia aparece como pérdida no técnica.
 * Los medidores sintéticos (factor k) se concentran aquí pero no suman al macromedidor, para no alterar el
 * balance de los dispositivos reales (ADR 0012).
 */
public final class Macrometer {

    private final String macromedidorId;
    private final String transformadorId;
    private final String circuitoId;
    private final List<SmartMeter> medidores;
    private final List<SmartMeter> sinteticos;
    private final double perdidasTecnicas;
    private final long semilla;
    private final String corrida;
    private final Clock reloj;
    private final SplittableRandom rnd;
    private final BigDecimal acumuladoInicialKwh;
    private long sumaVatiosSegundo;

    public Macrometer(String macromedidorId, String transformadorId, String circuitoId, List<SmartMeter> medidores,
                      List<SmartMeter> sinteticos, double perdidasTecnicas, long semilla, String corrida, Clock reloj) {
        this.macromedidorId = macromedidorId;
        this.transformadorId = transformadorId;
        this.circuitoId = circuitoId;
        this.medidores = List.copyOf(medidores);
        this.sinteticos = List.copyOf(sinteticos);
        this.perdidasTecnicas = perdidasTecnicas;
        this.semilla = semilla;
        this.corrida = corrida;
        this.reloj = reloj;
        this.rnd = Ids.aleatorio(semilla, macromedidorId);
        this.acumuladoInicialKwh = PerfilCarga.acumuladoInicial(rnd).multiply(BigDecimal.TEN);
    }

    public String macromedidorId() {
        return macromedidorId;
    }

    public String transformadorId() {
        return transformadorId;
    }

    public String circuitoId() {
        return circuitoId;
    }

    public List<SmartMeter> medidores() {
        return medidores;
    }

    public List<SmartMeter> sinteticos() {
        return sinteticos;
    }

    public BigDecimal acumuladoInicialKwh() {
        return acumuladoInicialKwh;
    }

    public long sumaVatiosSegundo() {
        return sumaVatiosSegundo;
    }

    /**
     * Recoge un intervalo: las lecturas de los medidores (reales y sintéticos) que no están en silencio y la del
     * propio macromedidor, que va al final. Todas llevan {@code emitidoEn} = ahora (reloj real).
     *
     * @param tick     índice del intervalo (para ids deterministas)
     * @param offsetSeg segundos simulados desde el inicio
     */
    public List<Datagrama> concentrar(long tick, Instant ts, int intervaloSeg, Escenario escenario, long offsetSeg) {
        List<Datagrama> out = new ArrayList<>(medidores.size() + sinteticos.size() + 1);
        long consumoRealW = 0;
        for (SmartMeter m : medidores) {
            SmartMeter.Medicion med = medir(m, ts, intervaloSeg, escenario, offsetSeg);
            if (med != null) {
                consumoRealW += med.potenciaRealW();
                out.add(datagrama(tick, m.id(), ts, med));
            }
        }
        for (SmartMeter m : sinteticos) {
            SmartMeter.Medicion med = medir(m, ts, intervaloSeg, escenario, offsetSeg);
            if (med != null) {
                out.add(datagrama(tick, m.id(), ts, med));
            }
        }
        Condicion c = escenario.condicion(macromedidorId, transformadorId, circuitoId, offsetSeg, intervaloSeg);
        if (!c.silencio()) {
            double ruido = 1 + (rnd.nextDouble() - 0.5) * 0.006;
            long macroW = Math.round(consumoRealW * (1 + perdidasTecnicas) * ruido);
            sumaVatiosSegundo += macroW * intervaloSeg;
            BigDecimal voltaje = PerfilCarga.voltaje(null, rnd);
            if (c.factorVoltaje() != 1.0) {
                voltaje = voltaje.multiply(BigDecimal.valueOf(c.factorVoltaje())).setScale(1, RoundingMode.HALF_UP);
            }
            BigDecimal acumulado = acumuladoInicialKwh.add(BigDecimal.valueOf(sumaVatiosSegundo)
                    .divide(BigDecimal.valueOf(3_600_000L), 3, RoundingMode.HALF_UP));
            out.add(datagrama(tick, macromedidorId, ts, new SmartMeter.Medicion(macromedidorId, macroW, macroW,
                    voltaje, acumulado, c.codigo())));
        }
        return out;
    }

    private SmartMeter.Medicion medir(SmartMeter m, Instant ts, int intervaloSeg, Escenario escenario, long offsetSeg) {
        Condicion c = escenario.condicion(m.id(), transformadorId, circuitoId, offsetSeg, intervaloSeg);
        return c.silencio() ? null : m.medir(ts, intervaloSeg, c);
    }

    private Datagrama datagrama(long tick, String dispositivoId, Instant ts, SmartMeter.Medicion m) {
        return new Datagrama(Ids.datagrama(semilla, corrida, dispositivoId, tick), dispositivoId, transformadorId, ts,
                m.voltajeRms(), m.potenciaActivaKw(), m.energiaAcumuladaKwh(), m.codigoEvento(), reloj.instant());
    }
}
