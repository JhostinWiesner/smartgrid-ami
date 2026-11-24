package co.edu.smartgrid.comun;

import co.edu.smartgrid.comun.topologia.DispositivoSintetico;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DispositivoSinteticoTest {

    @Test
    void idSinteticoEsDistinguibleYAsociadoAUnTransformador() {
        String id = DispositivoSintetico.id("T-101", 7);
        assertThat(id).isEqualTo("SYN-T-101-0007");
        assertThat(DispositivoSintetico.esSintetico(id)).isTrue();
        assertThat(DispositivoSintetico.transformadorDe(id)).contains("T-101");
        assertThat(DispositivoSintetico.esSintetico("SM-0001")).isFalse();
        assertThat(DispositivoSintetico.esSintetico("MACRO-T-101")).isFalse();
    }

    @Test
    void laIngestaAceptaRealesYSinteticosDeTransformadoresExistentes() {
        var topo = DatosDePrueba.topologia();
        assertThat(topo.admiteDispositivo("SM-0001", "T-101")).isTrue();
        assertThat(topo.admiteDispositivo("MACRO-T-101", "T-101")).isTrue();
        assertThat(topo.admiteDispositivo("SYN-T-101-0007", "T-101")).isTrue();
    }

    @Test
    void laIngestaRechazaInexistentesYDesajustes() {
        var topo = DatosDePrueba.topologia();
        assertThat(topo.admiteDispositivo("MACRO-T101", "T-101")).isFalse();       // sin normalizar
        assertThat(topo.admiteDispositivo("SM-0001", "T-102")).isFalse();          // otro transformador
        assertThat(topo.admiteDispositivo("SYN-T-101-0007", "T-102")).isFalse();
        assertThat(topo.admiteDispositivo("SYN-T-999-0001", "T-999")).isFalse();   // transformador inexistente
        assertThat(topo.admiteDispositivo("SM-9999", "T-101")).isFalse();
    }
}
