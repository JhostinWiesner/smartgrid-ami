package co.edu.smartgrid.comun;

import co.edu.smartgrid.comun.energia.AcumuladorPotencia;
import co.edu.smartgrid.comun.energia.EnergiaMensual;
import co.edu.smartgrid.comun.energia.Lectura;
import co.edu.smartgrid.comun.energia.PotenciaMensual;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Integración de potencia con series sintéticas (ADR 0006): kWh = Σ kW × 30 s = Σ W / 120000. */
class IntegracionPotenciaTest {

    private static Lectura l(String dispositivo, String ts, String kw) {
        return new Lectura(dispositivo, "T-1", Instant.parse(ts), new BigDecimal(kw), BigDecimal.ZERO);
    }

    @Test
    void sumaEnVatiosEnterosSinErrorDeCotaFlotante() {
        // 0.1 + 0.2 + 0.3 en double da 0.6000000000000001; en vatios enteros da exactamente 600
        var acc = new AcumuladorPotencia();
        acc.agregar(l("SM-1", "2025-01-01T00:00:00Z", "0.100"));
        acc.agregar(l("SM-1", "2025-01-01T00:00:30Z", "0.200"));
        acc.agregar(l("SM-1", "2025-01-01T00:01:00Z", "0.300"));
        PotenciaMensual p = acc.resultado().get("SM-1").get(YearMonth.of(2025, 1));
        assertThat(p.sumaPotenciaW()).isEqualTo(600L);
        assertThat(p.lecturas()).isEqualTo(3);
    }

    @Test
    void unaHoraA1kwSonUnKwh() {
        // 120 lecturas de 30 s = 1 hora; 1.000 kW x 1 h = 1.00 kWh
        var acc = new AcumuladorPotencia();
        for (int i = 0; i < 120; i++) {
            acc.agregar(new Lectura("SM-1", "T-1", Instant.parse("2025-03-10T00:00:00Z").plusSeconds(30L * i),
                    new BigDecimal("1.000"), BigDecimal.ZERO));
        }
        PotenciaMensual p = acc.resultado().get("SM-1").get(YearMonth.of(2025, 3));
        assertThat(p.sumaPotenciaW()).isEqualTo(120_000L);
        assertThat(EnergiaMensual.kwh(p.sumaPotenciaW())).isEqualByComparingTo("1.00");
    }

    @Test
    void lecturasSeAgrupanPorMesUtcYPorDispositivo() {
        var acc = new AcumuladorPotencia();
        acc.agregar(l("SM-1", "2025-01-31T23:59:30Z", "1.000"));
        acc.agregar(l("SM-1", "2025-02-01T00:00:00Z", "2.000"));
        acc.agregar(l("SM-2", "2025-02-01T00:00:30Z", "4.000"));
        Map<String, Map<YearMonth, PotenciaMensual>> r = acc.resultado();
        assertThat(r.get("SM-1").get(YearMonth.of(2025, 1)).sumaPotenciaW()).isEqualTo(1000L);
        assertThat(r.get("SM-1").get(YearMonth.of(2025, 2)).sumaPotenciaW()).isEqualTo(2000L);
        assertThat(r.get("SM-2").get(YearMonth.of(2025, 2)).sumaPotenciaW()).isEqualTo(4000L);
    }

    @Test
    void conversionRedondeaHalfUpADosDecimalesAlFinal() {
        assertThat(EnergiaMensual.kwh(600)).isEqualByComparingTo("0.01");   // 0.005 -> 0.01
        assertThat(EnergiaMensual.kwh(599)).isEqualByComparingTo("0.00");   // 0.00499...
        assertThat(EnergiaMensual.kwh(3_670_751_000L / 1000)).isEqualByComparingTo("30.59");
        assertThat(EnergiaMensual.kwh(120_000)).isEqualByComparingTo("1.00");
        assertThat(EnergiaMensual.kwh(-600)).isEqualByComparingTo("-0.01");
    }

    @Test
    void intervaloConfigurable() {
        // 60 s: 1 kW durante 60 lecturas = 1 kWh
        assertThat(EnergiaMensual.kwh(60_000, 60)).isEqualByComparingTo("1.00");
    }

    @Test
    void mesLargoDe31DiasNoPierdeLecturas() {
        var acc = new AcumuladorPotencia();
        List<Lectura> ls = new ArrayList<>();
        Instant t = Instant.parse("2025-01-01T00:00:00Z");
        while (t.isBefore(Instant.parse("2025-02-01T00:00:00Z"))) {
            ls.add(new Lectura("SM-1", "T-1", t, new BigDecimal("0.500"), BigDecimal.ZERO));
            t = t.plusSeconds(30);
        }
        ls.forEach(acc::agregar);
        PotenciaMensual p = acc.resultado().get("SM-1").get(YearMonth.of(2025, 1));
        assertThat(p.lecturas()).isEqualTo(89_280);        // 31 d x 2880
        assertThat(p.sumaPotenciaW()).isEqualTo(89_280L * 500);
        assertThat(EnergiaMensual.kwh(p.sumaPotenciaW())).isEqualByComparingTo("372.00"); // 0.5 kW x 744 h
    }
}
