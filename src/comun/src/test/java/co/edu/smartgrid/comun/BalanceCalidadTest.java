package co.edu.smartgrid.comun;

import co.edu.smartgrid.comun.balance.Balance;
import co.edu.smartgrid.comun.balance.BalanceCircuito;
import co.edu.smartgrid.comun.balance.BalanceTransformador;
import co.edu.smartgrid.comun.balance.CalidadDatos;
import co.edu.smartgrid.comun.balance.Criticos;
import co.edu.smartgrid.comun.energia.PotenciaMensual;
import org.junit.jupiter.api.Test;

import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Meses incompletos y sin datos del macromedidor: se calculan y se marcan, nunca lanzan excepción. */
class BalanceCalidadTest {

    private static final YearMonth ENE = YearMonth.of(2025, 1);

    private static Map<String, Map<YearMonth, PotenciaMensual>> copia() {
        Map<String, Map<YearMonth, PotenciaMensual>> m = new HashMap<>();
        DatosDePrueba.potencia().forEach((k, v) -> m.put(k, new HashMap<>(v)));
        return m;
    }

    private static BalanceTransformador t101(List<BalanceTransformador> bs) {
        return bs.stream().filter(b -> b.transformadorId().equals("T-101") && b.mes().equals(ENE)).findFirst()
                .orElseThrow();
    }

    @Test
    void medidorSinDatosMarcaElMesIncompletoYSeCalculaConLosDisponibles() {
        var potencia = copia();
        potencia.get("SM-0001").remove(ENE);
        BalanceTransformador b = t101(Balance.calcular(DatosDePrueba.topologia(), potencia));
        assertThat(b.calidad()).isEqualTo(CalidadDatos.INCOMPLETO);
        assertThat(b.dispositivosSinDatos()).containsExactly("SM-0001");
        assertThat(b.inyectadaKwh()).isEqualByComparingTo("30582.36");
        assertThat(b.registradaKwh()).isLessThan(DatosDePrueba.balances().stream()
                .filter(x -> x.transformadorId().equals("T-101") && x.mes().equals(ENE)).findFirst().get()
                .registradaKwh());
        assertThat(b.clasificacion()).isNotNull();
    }

    @Test
    void macromedidorSinLecturasMarcaSinDatosYContinuaElAnalisis() {
        var potencia = copia();
        potencia.get("MACRO-T-101").remove(ENE);
        List<BalanceTransformador> todos = Balance.calcular(DatosDePrueba.topologia(), potencia);
        BalanceTransformador b = t101(todos);
        assertThat(b.calidad()).isEqualTo(CalidadDatos.SIN_DATOS_MACROMEDIDOR);
        assertThat(b.porcentajePerdidas()).isNull();
        assertThat(b.clasificacion()).isNull();
        assertThat(todos).hasSize(960);
    }

    @Test
    void energiaInyectadaCeroNoLanzaExcepcion() {
        var potencia = copia();
        potencia.get("MACRO-T-101").put(ENE, new PotenciaMensual("MACRO-T-101", "T-101", ENE, 0L, 89_280));
        List<BalanceTransformador> todos = Balance.calcular(DatosDePrueba.topologia(), potencia);
        assertThat(t101(todos).calidad()).isEqualTo(CalidadDatos.SIN_DATOS_MACROMEDIDOR);
        assertThat(todos).hasSize(960);
    }

    @Test
    void sinDatosNoEsCriticoNiSumaAlCircuito() {
        var potencia = copia();
        potencia.get("MACRO-T-101").remove(ENE);
        List<BalanceTransformador> todos = Balance.calcular(DatosDePrueba.topologia(), potencia);
        BalanceCircuito c = Balance.circuito(DatosDePrueba.topologia(), todos, "MT-01", ENE);
        BalanceCircuito normal = Balance.circuito(DatosDePrueba.topologia(), DatosDePrueba.balances(), "MT-01", ENE);
        assertThat(c.inyectadaKwh()).isLessThan(normal.inyectadaKwh());
        assertThat(c.incompleto()).isTrue();
        assertThat(normal.incompleto()).isFalse();
        assertThat(Criticos.transformadoresCriticos(todos)).doesNotContain("T-101");
    }
}
