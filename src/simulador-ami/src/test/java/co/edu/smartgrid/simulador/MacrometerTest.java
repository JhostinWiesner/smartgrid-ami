package co.edu.smartgrid.simulador;

import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.topologia.DispositivoSintetico;
import co.edu.smartgrid.simulador.borde.Macrometer;
import co.edu.smartgrid.simulador.escenario.Escenario;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MacrometerTest {

    private static final Instant T0 = Instant.parse("2025-01-01T12:00:00Z");

    @Test
    void concentraLosMedidoresDeSuTransformadorYElMacromedidorVaAlFinal() {
        Macrometer macro = Datos.macrometer("T-101", 42, 0, 1);
        List<Datagrama> ds = macro.concentrar(0, T0, 30, Escenario.vacio(), 0);
        assertThat(ds).hasSize(9);
        assertThat(ds.get(8).medidorId()).isEqualTo("MACRO-T-101");
        assertThat(ds).allSatisfy(d -> {
            assertThat(d.transformadorId()).isEqualTo("T-101");
            assertThat(Datos.topologia().admiteDispositivo(d.medidorId(), "T-101")).isTrue();
            assertThat(d.codigoEvento()).isEqualTo("NORMAL");
        });
    }

    @Test
    void valoresPlausiblesPorTipoDeUsuario() {
        Macrometer macro = Datos.macrometer("T-101", 42, 0, 1);
        for (int i = 0; i < 100; i++) {
            for (Datagrama d : macro.concentrar(i, T0.plusSeconds(30L * i), 30, Escenario.vacio(), 30L * i)) {
                double kw = d.potenciaActivaKw().doubleValue();
                double v = d.voltajeRms().doubleValue();
                var disp = Datos.topologia().dispositivo(d.medidorId()).orElseThrow();
                if ("Industrial".equals(disp.tipoUsuario())) {
                    assertThat(v).isBetween(200.0, 216.0);
                } else {
                    assertThat(v).isBetween(114.0, 126.0);
                }
                assertThat(kw).isPositive();
            }
        }
    }

    @Test
    void sinteticosTienenIdDistinguibleYNoSumanAlMacromedidor() {
        Macrometer sinK = Datos.macrometer("T-101", 42, 0, 1);
        Macrometer conK = Datos.macrometer("T-101", 42, 0, 10);
        var a = sinK.concentrar(0, T0, 30, Escenario.vacio(), 0);
        var b = conK.concentrar(0, T0, 30, Escenario.vacio(), 0);
        assertThat(b).hasSize(9 * 10);   // 8 reales + 81 sintéticos + macro = 9 x k
        assertThat(b.stream().filter(d -> DispositivoSintetico.esSintetico(d.medidorId()))).hasSize(81);
        assertThat(b.stream().filter(d -> DispositivoSintetico.esSintetico(d.medidorId())))
                .allSatisfy(d -> assertThat(Datos.topologia().admiteDispositivo(d.medidorId(), "T-101")).isTrue());
        // el macromedidor es idéntico con y sin sintéticos
        assertThat(b.get(b.size() - 1).potenciaActivaKw()).isEqualByComparingTo(a.get(a.size() - 1).potenciaActivaKw());
    }

    @Test
    void lastGaspEmiteUnaVezYDejaElDispositivoEnSilencio() {
        Escenario esc = Escenario.construir(Datos.topologia(), co.edu.smartgrid.comun.estado.CatalogoEventosCampo.porDefecto(),
                List.of("LAST_GASP@60:T-101+90"), List.of());
        Macrometer macro = Datos.macrometer("T-101", 42, 0, 1);
        assertThat(macro.concentrar(1, T0, 30, esc, 30)).extracting(Datagrama::codigoEvento).containsOnly("NORMAL");
        assertThat(macro.concentrar(2, T0, 30, esc, 60)).extracting(Datagrama::codigoEvento).containsOnly("LAST_GASP");
        assertThat(macro.concentrar(3, T0, 30, esc, 90)).isEmpty();
        assertThat(macro.concentrar(4, T0, 30, esc, 120)).isEmpty();
        assertThat(macro.concentrar(5, T0, 30, esc, 150)).hasSize(9);   // 150 = 60 + 90: reanuda
    }

    @Test
    void mismaSemillaMismosDatosYDistintaSemillaDistintos() {
        var a = Datos.macrometer("T-101", 42, 0, 1).concentrar(0, T0, 30, Escenario.vacio(), 0);
        var b = Datos.macrometer("T-101", 42, 0, 1).concentrar(0, T0, 30, Escenario.vacio(), 0);
        var c = Datos.macrometer("T-101", 43, 0, 1).concentrar(0, T0, 30, Escenario.vacio(), 0);
        assertThat(a).usingRecursiveFieldByFieldElementComparatorIgnoringFields("emitidoEn").isEqualTo(b);
        assertThat(a.get(0).id()).isNotEqualTo(c.get(0).id());
    }
}
