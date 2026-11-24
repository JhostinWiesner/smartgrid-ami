package co.edu.smartgrid.comun.balance;

import co.edu.smartgrid.comun.energia.EnergiaMensual;
import co.edu.smartgrid.comun.energia.PotenciaMensual;
import co.edu.smartgrid.comun.modelo.Circuito;
import co.edu.smartgrid.comun.modelo.Transformador;
import co.edu.smartgrid.comun.topologia.Topologia;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** Balance energético y pérdidas (R7; ADR 0006 y 0007). Funciones puras; nunca lanzan por datos faltantes. */
public final class Balance {

    private static final BigDecimal CIEN = BigDecimal.valueOf(100);

    private Balance() { }

    /**
     * Pérdida(T,m) = E(macromedidor) − Σ E(medidores), calculada sobre las sumas exactas de potencia en vatios;
     * cada magnitud se convierte a kWh una sola vez al final (HALF_UP, 2 decimales). %Pérdida = Pérdida /
     * E(macromedidor) × 100, 2 decimales, también desde los vatios exactos.
     *
     * <p>Se calcula cada mes para el que algún dispositivo del transformador tenga datos. Si falta algún medidor
     * el mes es INCOMPLETO (se calcula con los disponibles). Si no hay datos del macromedidor o su energía es
     * cero, el mes es SIN_DATOS_MACROMEDIDOR y pérdidas, porcentaje y clasificación quedan nulos.
     *
     * @param potencia dispositivo → (mes → suma de potencia en W)
     * @return ordenado por mes y luego por transformador
     */
    public static List<BalanceTransformador> calcular(Topologia topologia,
                                                      Map<String, Map<YearMonth, PotenciaMensual>> potencia) {
        List<BalanceTransformador> out = new ArrayList<>();
        for (Transformador t : topologia.transformadores()) {
            TreeSet<YearMonth> meses = new TreeSet<>(potencia.getOrDefault(t.macromedidorId(), Map.of()).keySet());
            for (String m : t.medidorIds()) {
                meses.addAll(potencia.getOrDefault(m, Map.of()).keySet());
            }
            for (YearMonth mes : meses) {
                out.add(balanceDe(t, mes, potencia));
            }
        }
        out.sort(Comparator.comparing(BalanceTransformador::mes).thenComparing(BalanceTransformador::transformadorId));
        return out;
    }

    private static BalanceTransformador balanceDe(Transformador t, YearMonth mes,
                                                  Map<String, Map<YearMonth, PotenciaMensual>> potencia) {
        long registradaW = 0;
        List<String> faltantes = new ArrayList<>();
        for (String m : t.medidorIds()) {
            PotenciaMensual p = potencia.getOrDefault(m, Map.of()).get(mes);
            if (p == null) {
                faltantes.add(m);
            } else {
                registradaW += p.sumaPotenciaW();
            }
        }
        PotenciaMensual macro = potencia.getOrDefault(t.macromedidorId(), Map.of()).get(mes);
        BigDecimal registrada = EnergiaMensual.kwh(registradaW);
        BigDecimal inyectada = macro == null ? BigDecimal.ZERO.setScale(2) : EnergiaMensual.kwh(macro.sumaPotenciaW());
        if (macro == null || inyectada.signum() == 0) {
            List<String> sinDatos = new ArrayList<>(faltantes);
            if (macro == null) {
                sinDatos.add(t.macromedidorId());
            }
            return new BalanceTransformador(mes, t.id(), t.circuitoId(), inyectada, registrada, null, null, null,
                    CalidadDatos.SIN_DATOS_MACROMEDIDOR, sinDatos);
        }
        long perdidasW = macro.sumaPotenciaW() - registradaW;
        BigDecimal perdidas = EnergiaMensual.kwh(perdidasW);
        BigDecimal pct = BigDecimal.valueOf(perdidasW).multiply(CIEN)
                .divide(BigDecimal.valueOf(macro.sumaPotenciaW()), 2, RoundingMode.HALF_UP);
        return new BalanceTransformador(mes, t.id(), t.circuitoId(), inyectada, registrada, perdidas, pct,
                ClasificacionPerdidas.clasificar(pct),
                faltantes.isEmpty() ? CalidadDatos.COMPLETO : CalidadDatos.INCOMPLETO, faltantes);
    }

    /**
     * Balance de un circuito en un mes: suma (campo a campo) de los balances de sus transformadores con macromedidor válido.
     * Los transformadores SIN_DATOS_MACROMEDIDOR no suman y marcan el circuito como incompleto.
     */
    public static BalanceCircuito circuito(Topologia topologia, List<BalanceTransformador> balances,
                                           String circuitoId, YearMonth mes) {
        Circuito c = topologia.circuito(circuitoId);
        BigDecimal inyectada = BigDecimal.ZERO;
        BigDecimal registrada = BigDecimal.ZERO;
        BigDecimal perdidas = BigDecimal.ZERO;
        boolean incompleto = false;
        int usables = 0;
        for (BalanceTransformador b : balances) {
            if (!b.mes().equals(mes) || !c.transformadorIds().contains(b.transformadorId())) {
                continue;
            }
            if (b.calidad() == CalidadDatos.SIN_DATOS_MACROMEDIDOR) {
                incompleto = true;
                continue;
            }
            incompleto |= b.calidad() == CalidadDatos.INCOMPLETO;
            inyectada = inyectada.add(b.inyectadaKwh());
            registrada = registrada.add(b.registradaKwh());
            perdidas = perdidas.add(b.perdidasKwh());
            usables++;
        }
        if (usables == 0 || inyectada.signum() == 0) {
            return new BalanceCircuito(mes, circuitoId, inyectada, registrada, null, null, null, true);
        }
        BigDecimal pct = perdidas.multiply(CIEN).divide(inyectada, 2, RoundingMode.HALF_UP);
        return new BalanceCircuito(mes, circuitoId, inyectada, registrada, perdidas, pct,
                ClasificacionPerdidas.clasificar(pct), incompleto);
    }

    /** Balance de todos los circuitos y meses presentes en {@code balances}. */
    public static List<BalanceCircuito> circuitos(Topologia topologia, List<BalanceTransformador> balances) {
        List<BalanceCircuito> out = new ArrayList<>();
        for (YearMonth mes : new TreeSet<>(balances.stream().map(BalanceTransformador::mes).toList())) {
            for (Circuito c : topologia.circuitos()) {
                boolean hay = balances.stream().anyMatch(b -> b.mes().equals(mes)
                        && c.transformadorIds().contains(b.transformadorId()));
                if (hay) {
                    out.add(circuito(topologia, balances, c.id(), mes));
                }
            }
        }
        return out;
    }
}
