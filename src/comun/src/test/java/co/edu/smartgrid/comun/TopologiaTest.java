package co.edu.smartgrid.comun;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TopologiaTest {

    @Test
    void cargaLaTopologiaCompleta() {
        var t = DatosDePrueba.topologia();
        assertThat(t.circuitos()).hasSize(4);
        assertThat(t.transformadores()).hasSize(80);
        assertThat(t.dispositivos()).hasSize(720);
        assertThat(t.transformador("T-101").medidorIds()).hasSize(8);
        assertThat(t.transformador("T-101").macromedidorId()).isEqualTo("MACRO-T-101");
        assertThat(t.circuito("MT-01").transformadorIds()).contains("T-101");
        assertThat(t.dispositivo("SM-0001").orElseThrow().transformadorId()).isEqualTo("T-101");
    }
}
