package co.edu.smartgrid.comun;

import co.edu.smartgrid.comun.balance.BalanceCircuito;
import co.edu.smartgrid.comun.balance.BalanceTransformador;
import co.edu.smartgrid.comun.balance.Balance;
import co.edu.smartgrid.comun.balance.ClasificacionPerdidas;
import co.edu.smartgrid.comun.balance.Criticos;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class CriticosTest {

    @Test
    void transformadoresCriticosDelPiloto() {
        Set<String> criticos = Criticos.transformadoresCriticos(DatosDePrueba.balances());
        assertThat(criticos).containsExactlyInAnyOrder("T-102", "T-115", "T-205", "T-308", "T-412");
    }

    @Test
    void sumanExactamente42MesesEnAltoRiesgo() {
        Set<String> criticos = Criticos.transformadoresCriticos(DatosDePrueba.balances());
        long mesesEnAltoRiesgo = DatosDePrueba.balances().stream()
                .filter(b -> criticos.contains(b.transformadorId()))
                .filter(b -> ClasificacionPerdidas.esAltoRiesgo(b.clasificacion()))
                .count();
        assertThat(mesesEnAltoRiesgo).isEqualTo(42);
    }

    @Test
    void loscuatroCircuitosSalenCriticos() {
        Set<String> criticos = Criticos.transformadoresCriticos(DatosDePrueba.balances());
        Set<String> circuitos = Criticos.circuitosCriticos(DatosDePrueba.topologia(), criticos);
        assertThat(circuitos).hasSize(4).containsExactlyInAnyOrderElementsOf(
                DatosDePrueba.topologia().circuitos().stream().map(c -> c.id()).toList());
    }

    @Test
    void unMesAisladoEnAltoRiesgoNoEsCritico() {
        var alto = bal(YearMonth.of(2025, 3), "T-X", "12.00");
        var normal = bal(YearMonth.of(2025, 4), "T-X", "3.00");
        var alto2 = bal(YearMonth.of(2025, 5), "T-X", "15.00");
        assertThat(Criticos.transformadoresCriticos(List.of(alto, normal, alto2))).isEmpty();
    }

    @Test
    void dosMesesConsecutivosEnAltoRiesgoSonCriticos_tambienAlCruzarElAnio() {
        var dic = bal(YearMonth.of(2025, 12), "T-X", "11.00");
        var ene = bal(YearMonth.of(2026, 1), "T-X", "10.01");
        assertThat(Criticos.transformadoresCriticos(List.of(ene, dic))).containsExactly("T-X");
    }

    @Test
    void clasificacionUsaUmbralEstrictoDel10Porciento() {
        assertThat(ClasificacionPerdidas.clasificar(new BigDecimal("10.00")))
                .isEqualTo("NORMAL (Pérdidas técnicas operativas)");
        assertThat(ClasificacionPerdidas.clasificar(new BigDecimal("10.01")))
                .isEqualTo("ALTO RIESGO (Pérdidas no técnicas / Fraude severo)");
    }

    @Test
    void balanceDeCircuitoEsLaSumaDeSusTransformadores() {
        List<BalanceTransformador> todos = DatosDePrueba.balances();
        BalanceCircuito c = Balance.circuito(DatosDePrueba.topologia(), todos, "MT-01", YearMonth.of(2025, 1));
        List<BalanceTransformador> deMt01 = todos.stream()
                .filter(b -> b.circuitoId().equals("MT-01") && b.mes().equals(YearMonth.of(2025, 1))).toList();
        assertThat(c.inyectadaKwh()).isEqualByComparingTo(
                deMt01.stream().map(BalanceTransformador::inyectadaKwh).reduce(BigDecimal.ZERO, BigDecimal::add));
        assertThat(c.perdidasKwh()).isEqualByComparingTo(
                deMt01.stream().map(BalanceTransformador::perdidasKwh).reduce(BigDecimal.ZERO, BigDecimal::add));
        assertThat(c.porcentajePerdidas().scale()).isEqualTo(2);
    }

    private static BalanceTransformador bal(YearMonth mes, String t, String pct) {
        BigDecimal p = new BigDecimal(pct);
        return new BalanceTransformador(mes, t, "MT-X", new BigDecimal("100"), new BigDecimal("90"),
                new BigDecimal("10"), p, ClasificacionPerdidas.clasificar(p));
    }
}
