package co.edu.smartgrid.comun.balance;

import co.edu.smartgrid.comun.modelo.Circuito;
import co.edu.smartgrid.comun.topologia.Topologia;

import java.time.YearMonth;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.List;

/** Transformadores y circuitos críticos (ADR 0007). */
public final class Criticos {

    private Criticos() { }

    /** Transformador crítico: ALTO RIESGO en 2 o más meses consecutivos (calendario; dic→ene cuenta). */
    public static Set<String> transformadoresCriticos(List<BalanceTransformador> balances) {
        Map<String, Set<YearMonth>> mesesAlto = new HashMap<>();
        for (BalanceTransformador b : balances) {
            if (ClasificacionPerdidas.esAltoRiesgo(b.clasificacion())) {
                mesesAlto.computeIfAbsent(b.transformadorId(), k -> new TreeSet<>()).add(b.mes());
            }
        }
        Set<String> criticos = new HashSet<>();
        mesesAlto.forEach((t, meses) -> {
            if (meses.stream().anyMatch(m -> meses.contains(m.plusMonths(1)))) {
                criticos.add(t);
            }
        });
        return criticos;
    }

    /** Circuito crítico: contiene al menos un transformador crítico. */
    public static Set<String> circuitosCriticos(Topologia topologia, Set<String> transformadoresCriticos) {
        Set<String> out = new HashSet<>();
        for (Circuito c : topologia.circuitos()) {
            if (c.transformadorIds().stream().anyMatch(transformadoresCriticos::contains)) {
                out.add(c.id());
            }
        }
        return out;
    }
}
