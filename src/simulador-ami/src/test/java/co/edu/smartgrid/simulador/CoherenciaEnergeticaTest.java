package co.edu.smartgrid.simulador;

import co.edu.smartgrid.comun.balance.Balance;
import co.edu.smartgrid.comun.balance.BalanceTransformador;
import co.edu.smartgrid.comun.balance.ClasificacionPerdidas;
import co.edu.smartgrid.comun.energia.AcumuladorPotencia;
import co.edu.smartgrid.comun.energia.EnergiaMensual;
import co.edu.smartgrid.comun.energia.Lectura;
import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.simulador.borde.Macrometer;
import co.edu.smartgrid.simulador.escenario.Escenario;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** El acumulado emitido es la integral exacta de la potencia emitida (ADR 0006) y el balance de comun lo confirma. */
class CoherenciaEnergeticaTest {

    private static final Instant INICIO = Instant.parse("2025-01-01T00:00:00Z");

    private static List<Datagrama> simular(Macrometer macro, int ticks) {
        List<Datagrama> todos = new ArrayList<>();
        for (int i = 0; i < ticks; i++) {
            todos.addAll(macro.concentrar(i, INICIO.plusSeconds(30L * i), 30, Escenario.vacio(), 30L * i));
        }
        return todos;
    }

    @Test
    void acumuladoEsLaIntegralExactaDeLaPotenciaEmitida() {
        Macrometer macro = Datos.macrometer("T-101", 42, 0.0, 1);
        List<Datagrama> ds = simular(macro, 2880);   // un día
        for (var meter : macro.medidores()) {
            List<Datagrama> propios = ds.stream().filter(d -> d.medidorId().equals(meter.id())).toList();
            long sumaW = propios.stream()
                    .mapToLong(d -> d.potenciaActivaKw().movePointRight(3).longValueExact()).sum();
            BigDecimal esperado = meter.acumuladoInicialKwh().add(EnergiaMensualSinRedondeo.kwh(sumaW));
            BigDecimal emitido = propios.get(propios.size() - 1).energiaAcumuladaKwh();
            // solo se redondea el valor emitido (3 decimales): error ≤ 0.0005 kWh, sin deriva por 2880 incrementos
            assertThat(emitido).isCloseTo(esperado, within(new BigDecimal("0.0005")));
            assertThat(meter.sumaVatiosSegundo()).isEqualTo(sumaW * 30);
        }
    }

    @Test
    void elAcumuladoNuncaDecrece() {
        List<Datagrama> ds = simular(Datos.macrometer("T-102", 7, 0.0, 1), 200);
        for (String id : ds.stream().map(Datagrama::medidorId).distinct().toList()) {
            var acum = ds.stream().filter(d -> d.medidorId().equals(id)).map(Datagrama::energiaAcumuladaKwh).toList();
            for (int i = 1; i < acum.size(); i++) {
                assertThat(acum.get(i)).isGreaterThanOrEqualTo(acum.get(i - 1));
            }
        }
    }

    @Test
    void sinFraudeElMacromedidorMideLosMedidoresMasPerdidasTecnicasDel3_3Porciento() {
        BalanceTransformador b = balance("T-101", 0.0);
        assertThat(b.porcentajePerdidas().doubleValue()).isBetween(3.0, 3.6);
        assertThat(b.clasificacion()).isEqualTo(ClasificacionPerdidas.NORMAL);
    }

    @Test
    void conFraudeLosMediadoresRegistranDeMenosYApareceAltoRiesgo() {
        BalanceTransformador b = balance("T-102", 0.30);
        assertThat(b.porcentajePerdidas().doubleValue()).isGreaterThan(10.0);
        assertThat(b.clasificacion()).isEqualTo(ClasificacionPerdidas.ALTO_RIESGO);
    }

    /** Lo emitido pasa por el cálculo de comun (potencia → vatios exactos → balance). */
    private static BalanceTransformador balance(String trafo, double fraude) {
        Macrometer macro = Datos.macrometer(trafo, 42, fraude, 1);
        var acc = new AcumuladorPotencia();
        for (Datagrama d : simular(macro, 2 * 60 * 24)) {
            acc.agregar(new Lectura(d.medidorId(), d.transformadorId(), d.timestamp(), d.potenciaActivaKw(),
                    d.energiaAcumuladaKwh()));
        }
        List<BalanceTransformador> bs = Balance.calcular(Datos.topologia(), acc.resultado());
        return bs.stream().filter(x -> x.transformadorId().equals(trafo) && x.mes().equals(YearMonth.of(2025, 1)))
                .findFirst().orElseThrow();
    }

    /** kWh sin redondear (ΣW / 120000), para comparar contra el acumulado emitido. */
    private static final class EnergiaMensualSinRedondeo {
        static BigDecimal kwh(long sumaW) {
            return new BigDecimal(sumaW).multiply(BigDecimal.valueOf(EnergiaMensual.INTERVALO_SEGUNDOS))
                    .divide(BigDecimal.valueOf(3_600_000L), 10, java.math.RoundingMode.HALF_UP);
        }
    }
}
