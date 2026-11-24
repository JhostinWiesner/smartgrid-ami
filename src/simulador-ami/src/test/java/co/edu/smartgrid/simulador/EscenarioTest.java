package co.edu.smartgrid.simulador;

import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.simulador.escenario.Condicion;
import co.edu.smartgrid.simulador.escenario.Escenario;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EscenarioTest {

    private static Escenario esc(List<String> eventos, List<String> cortes) {
        return Escenario.construir(Datos.topologia(), CatalogoEventosCampo.porDefecto(), eventos, cortes);
    }

    @Test
    void lastGaspDeUnCircuitoAfectaATodosSusDispositivos() {
        Escenario e = esc(List.of("LAST_GASP@60:MT-01+120"), List.of());
        assertThat(e.condicion("SM-0001", "T-101", "MT-01", 60, 30).codigo()).isEqualTo("LAST_GASP");
        assertThat(e.condicion("MACRO-T-101", "T-101", "MT-01", 60, 30).codigo()).isEqualTo("LAST_GASP");
        assertThat(e.condicion("SM-0001", "T-101", "MT-01", 90, 30).silencio()).isTrue();
        assertThat(e.condicion("SM-0001", "T-101", "MT-01", 180, 30).silencio()).isFalse();   // 60 + 120: reanuda
        assertThat(e.condicion("SM-0001", "T-101", "MT-01", 30, 30)).isSameAs(Condicion.NORMAL);
        // otro circuito no se ve afectado
        assertThat(e.condicion("SM-0200", "T-201", "MT-02", 60, 30)).isSameAs(Condicion.NORMAL);
    }

    @Test
    void eventosPuntualesDuranUnaLecturaYSeAlineanAlIntervalo() {
        Escenario e = esc(List.of("OVERLOAD@45:T-101", "VOLTAGE_SAG@30:SM-0002", "TAMPER_ALARM@30:SM-0010"), List.of());
        assertThat(e.condicion("SM-0001", "T-101", "MT-01", 30, 30)).isSameAs(Condicion.NORMAL);
        assertThat(e.condicion("SM-0001", "T-101", "MT-01", 60, 30).codigo()).isEqualTo("OVERLOAD");   // 45 → 60
        assertThat(e.condicion("SM-0001", "T-101", "MT-01", 90, 30)).isSameAs(Condicion.NORMAL);
        assertThat(e.condicion("SM-0002", "T-101", "MT-01", 30, 30).codigo()).isEqualTo("VOLTAGE_SAG");
        assertThat(e.condicion("SM-0010", "T-102", "MT-01", 30, 30).codigo()).isEqualTo("TAMPER_ALARM");
    }

    @Test
    void reportesDeCampoSeDisparanEnSuInstante() {
        Escenario e = esc(List.of("REPORTE@30:ACEITE_DIELECTRICO_DEGRADADO:T-101:SM-0002", "REPORTES_CSV@60"), List.of());
        assertThat(e.reportesEn(30, 30)).singleElement().satisfies(ev -> {
            assertThat(ev.codigoCampo()).isEqualTo("ACEITE_DIELECTRICO_DEGRADADO");
            assertThat(ev.medidorId()).isEqualTo("SM-0002");
        });
        assertThat(e.reportesEn(60, 30)).singleElement().satisfies(ev ->
                assertThat(ev.tipo()).isEqualTo(Escenario.Tipo.REPORTES_CSV));
        assertThat(e.reportesEn(90, 30)).isEmpty();
    }

    @Test
    void corteDeRedSeAplicaPorMacromedidorYLaDejaSinRedElTransformadorCompleto() {
        Escenario e = esc(List.of(), List.of("T-101,MACRO-T-102@60+120", "MT-03@0+30"));
        assertThat(e.sinRed("MACRO-T-101", 59)).isFalse();
        assertThat(e.sinRed("MACRO-T-101", 60)).isTrue();
        assertThat(e.sinRed("MACRO-T-102", 179)).isTrue();
        assertThat(e.sinRed("MACRO-T-102", 180)).isFalse();
        assertThat(e.sinRed("MACRO-T-103", 60)).isFalse();
        assertThat(e.sinRed("MACRO-T-301", 0)).isTrue();    // circuito MT-03 completo
        assertThat(e.sinRed("MACRO-T-101", 0)).isFalse();
    }

    @Test
    void especificacionesInvalidasSeRechazanConMensajeClaro() {
        assertThatThrownBy(() -> esc(List.of("LAST_GASP@60:MT-99"), List.of())).hasMessageContaining("objetivo desconocido");
        assertThatThrownBy(() -> esc(List.of("REPORTE@30:TEXTO_LIBRE:T-101"), List.of()))
                .hasMessageContaining("catálogo");
        assertThatThrownBy(() -> esc(List.of("REPORTE@30:FUSIBLE_PRIMARIO_FUNDIDO:T-101:SM-0500"), List.of()))
                .hasMessageContaining("inexistente");
        assertThatThrownBy(() -> esc(List.of("EXPLOTAR@30:T-101"), List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> esc(List.of(), List.of("T-101@60"))).hasMessageContaining("Corte de red inválido");
    }
}
