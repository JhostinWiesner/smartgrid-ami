package co.edu.smartgrid.comun.balance;

import co.edu.smartgrid.comun.energia.PotenciaMensual;
import co.edu.smartgrid.comun.modelo.Circuito;
import co.edu.smartgrid.comun.topologia.Topologia;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Cálculo completo del análisis anual (R7) a partir de la suma mensual de potencia de cada dispositivo (ADR 0006):
 * balance por transformador y circuito, clasificación y críticos con su detalle (ADR 0007). Es el mismo cálculo para el
 * monolito y para el coordinador de la arquitectura distribuida; no usa red ni base de datos.
 */
public final class AnalisisAnual {

    private AnalisisAnual() { }

    /**
     * Elemento crítico. Transformador: {@code primerMes} es el primer mes del primer par consecutivo en ALTO RIESGO y
     * {@code mesesAltoRiesgo} el total de meses en ALTO RIESGO. Circuito: el menor {@code primerMes} de sus
     * transformadores críticos y la suma de sus meses.
     */
    public record CriticoDetalle(String tipo, String elementoId, YearMonth primerMes, int mesesAltoRiesgo) { }

    public record Resultado(List<BalanceTransformador> balancesTransformador, List<BalanceCircuito> balancesCircuito,
                            List<CriticoDetalle> criticos) { }

    public static Resultado calcular(Topologia topologia, Map<String, Map<YearMonth, PotenciaMensual>> potencia) {
        List<BalanceTransformador> balances = Balance.calcular(topologia, potencia);
        List<BalanceCircuito> circuitos = Balance.circuitos(topologia, balances);
        return new Resultado(balances, circuitos, criticos(topologia, balances));
    }

    /** Transformadores críticos (ordenados por id) y después circuitos críticos (ordenados por id). */
    public static List<CriticoDetalle> criticos(Topologia topologia, List<BalanceTransformador> balances) {
        Set<String> criticos = Criticos.transformadoresCriticos(balances);
        Map<String, TreeSet<YearMonth>> altos = new HashMap<>();
        for (BalanceTransformador b : balances) {
            if (criticos.contains(b.transformadorId()) && ClasificacionPerdidas.esAltoRiesgo(b.clasificacion())) {
                altos.computeIfAbsent(b.transformadorId(), k -> new TreeSet<>()).add(b.mes());
            }
        }
        List<CriticoDetalle> out = new ArrayList<>();
        Map<String, YearMonth> primerMes = new HashMap<>();
        for (String t : new TreeSet<>(criticos)) {
            TreeSet<YearMonth> meses = altos.get(t);
            YearMonth primero = meses.stream().filter(m -> meses.contains(m.plusMonths(1))).findFirst().orElseThrow();
            primerMes.put(t, primero);
            out.add(new CriticoDetalle("TRANSFORMADOR", t, primero, meses.size()));
        }
        for (String circuito : new TreeSet<>(Criticos.circuitosCriticos(topologia, criticos))) {
            Circuito c = topologia.circuito(circuito);
            List<String> suyos = c.transformadorIds().stream().filter(criticos::contains).toList();
            YearMonth primero = suyos.stream().map(primerMes::get).min(YearMonth::compareTo).orElseThrow();
            int meses = suyos.stream().mapToInt(t -> altos.get(t).size()).sum();
            out.add(new CriticoDetalle("CIRCUITO", circuito, primero, meses));
        }
        return out;
    }
}
