package co.edu.smartgrid.comun;

import co.edu.smartgrid.comun.energia.EnergiaPorAcumulado;
import co.edu.smartgrid.comun.energia.Lectura;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class EnergiaPorAcumuladoTest {

    private static Lectura l(String ts, String kwh) {
        return new Lectura("SM-1", "T-1", Instant.parse(ts), BigDecimal.ZERO, new BigDecimal(kwh));
    }

    @Test
    void mesesIntermediosUsanLaPrimeraLecturaDelMesSiguiente() {
        var e = EnergiaPorAcumulado.porDispositivo(List.of(
                l("2025-01-01T00:00:00Z", "100.00"),
                l("2025-02-01T00:00:00Z", "150.50"),
                l("2025-03-01T00:00:00Z", "200.00"))).get("SM-1");
        assertThat(e.get(YearMonth.of(2025, 1))).isEqualByComparingTo("50.50");
        assertThat(e.get(YearMonth.of(2025, 2))).isEqualByComparingTo("49.50");
    }

    @Test
    void elUltimoMesUsaLaUltimaLecturaDelAnio() {
        var e = EnergiaPorAcumulado.porDispositivo(List.of(
                l("2025-12-01T00:00:00Z", "300.00"),
                l("2025-12-31T23:59:30Z", "340.25"))).get("SM-1");
        assertThat(e.get(YearMonth.of(2025, 12))).isEqualByComparingTo("40.25");
    }

    @Test
    void elOrdenDeEntradaNoImporta() {
        var e = EnergiaPorAcumulado.porDispositivo(List.of(
                l("2025-02-01T00:00:00Z", "150.00"),
                l("2025-01-01T00:00:00Z", "100.00"))).get("SM-1");
        assertThat(e.get(YearMonth.of(2025, 1))).isEqualByComparingTo("50.00");
    }

    @Test
    void unaSolaLecturaNoPermiteCalcularEnergia() {
        var e = EnergiaPorAcumulado.porDispositivo(List.of(l("2025-01-01T00:00:00Z", "100.00")));
        assertThat(e.getOrDefault("SM-1", java.util.Map.of())).isEmpty();
    }
}
