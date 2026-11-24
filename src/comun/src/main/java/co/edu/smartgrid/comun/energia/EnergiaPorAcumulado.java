package co.edu.smartgrid.comun.energia;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Energía mensual por dispositivo (ADR 0006):
 * E(m) = acumulado de la primera lectura del mes siguiente − acumulado de la primera lectura de m.
 * Para el último mes: acumulado de la última lectura − primera lectura del mes. Meses UTC (ADR 0005).
 */
public final class EnergiaPorAcumulado {

    private EnergiaPorAcumulado() { }

    /**
     * @param lecturas lecturas en cualquier orden (basta la primera de cada mes y la última del periodo)
     * @return dispositivo → (mes → kWh). Un mes sin lectura de cierre calculable no aparece.
     */
    public static Map<String, Map<YearMonth, BigDecimal>> porDispositivo(Collection<Lectura> lecturas) {
        Map<String, List<Lectura>> porDispositivo = new HashMap<>();
        for (Lectura l : lecturas) {
            porDispositivo.computeIfAbsent(l.dispositivoId(), k -> new ArrayList<>()).add(l);
        }
        Map<String, Map<YearMonth, BigDecimal>> out = new HashMap<>();
        porDispositivo.forEach((id, ls) -> out.put(id, calcular(ls)));
        return out;
    }

    private static Map<YearMonth, BigDecimal> calcular(List<Lectura> lecturas) {
        lecturas.sort(Comparator.comparing(Lectura::timestamp));
        Map<YearMonth, Lectura> primeraDelMes = new TreeMap<>();
        for (Lectura l : lecturas) {
            primeraDelMes.putIfAbsent(YearMonth.from(l.timestamp().atZone(ZoneOffset.UTC)), l);
        }
        Lectura ultima = lecturas.get(lecturas.size() - 1);
        YearMonth ultimoMes = ((TreeMap<YearMonth, Lectura>) primeraDelMes).lastKey();

        Map<YearMonth, BigDecimal> energia = new TreeMap<>();
        primeraDelMes.forEach((mes, inicio) -> {
            Lectura fin = primeraDelMes.get(mes.plusMonths(1));
            if (fin == null && mes.equals(ultimoMes)) {
                fin = ultima;
            }
            if (fin != null && fin.timestamp().isAfter(inicio.timestamp())) {
                energia.put(mes, fin.energiaAcumuladaKwh().subtract(inicio.energiaAcumuladaKwh()));
            }
        });
        return energia;
    }
}
