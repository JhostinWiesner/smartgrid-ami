package co.edu.smartgrid.comun;

import co.edu.smartgrid.comun.balance.BalanceTransformador;
import co.edu.smartgrid.comun.balance.CalidadDatos;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.YearMonth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** Caso de validación conocido (ADR 0006): T-101, enero de 2025. */
class BalanceT101EneroTest {

    @Test
    void t101EneroCoincideConLosValoresConocidos() {
        BalanceTransformador b = DatosDePrueba.balances().stream()
                .filter(x -> x.transformadorId().equals("T-101") && x.mes().equals(YearMonth.of(2025, 1)))
                .findFirst().orElseThrow();
        BigDecimal tol = new BigDecimal("0.01");

        // el macromedidor coincide exactamente; la referencia suma los medidores en coma flotante (±0.01)
        assertThat(b.inyectadaKwh()).isEqualByComparingTo("30582.36");
        assertThat(b.registradaKwh()).isCloseTo(new BigDecimal("29516.12"), within(tol));
        assertThat(b.perdidasKwh()).isCloseTo(new BigDecimal("1066.24"), within(tol));
        assertThat(b.porcentajePerdidas()).isEqualByComparingTo("3.49");
        assertThat(b.clasificacion()).isEqualTo("NORMAL (Pérdidas técnicas operativas)");
        assertThat(b.calidad()).isEqualTo(CalidadDatos.COMPLETO);
    }
}
