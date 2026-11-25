package co.edu.smartgrid.simulador;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OpcionesTest {

    @Test
    void valoresPorDefectoYParametrosDeLaLineaDeComandos() {
        Opciones o = Opciones.desdeArgs();
        assertThat(o.semilla).isEqualTo(42);
        assertThat(o.intervaloSeg).isEqualTo(30);
        assertThat(o.k).isEqualTo(1);
        assertThat(o.corrida).isNull();
        assertThat(Opciones.desdeArgs("--corrida=exp-1").corrida).isEqualTo("exp-1");

        Opciones p = Opciones.desdeArgs("--velocidad=10", "--k=50", "--duracion=60", "--url=http://h:9", "--semilla=7",
                "--lote=200", "--transporte=http", "--intervalo=10");
        assertThat(p.velocidad).isEqualTo(10);
        assertThat(p.k).isEqualTo(50);
        assertThat(p.duracionSeg).isEqualTo(60);
        assertThat(p.url).isEqualTo("http://h:9");
        assertThat(p.tamanoLote).isEqualTo(200);
        assertThat(p.intervaloSeg).isEqualTo(10);
    }

    @Test
    void escenariosPredefinidosAgreganEventos() {
        assertThat(Opciones.desdeArgs("--escenario=lastgasp-circuito").eventos).contains("LAST_GASP@30:MT-01+120");
        assertThat(Opciones.desdeArgs("--escenario=corte-red").cortes).isNotEmpty();
        assertThat(Opciones.desdeArgs("--escenario=fraude").fraude).isEqualTo("3");
        assertThat(Opciones.desdeArgs("--escenario=eventos-mixtos", "--evento=OVERLOAD@5:T-103").eventos).hasSize(6);
    }

    @Test
    void parametrosInvalidosFallanConMensaje() {
        assertThatThrownBy(() -> Opciones.desdeArgs("--lote=1001")).hasMessageContaining("máximo del contrato");
        assertThat(Opciones.desdeArgs("--lote=1000").tamanoLote).isEqualTo(1000);
        assertThat(Opciones.desdeArgs().tamanoLote).isLessThanOrEqualTo(1000);
        assertThatThrownBy(() -> Opciones.desdeArgs("--k=0")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Opciones.desdeArgs("--velocidad=rapido")).hasMessageContaining("Valor no válido");
        assertThatThrownBy(() -> Opciones.desdeArgs("--nada=1")).hasMessageContaining("desconocida");
        assertThatThrownBy(() -> Opciones.desdeArgs("--escenario=x")).hasMessageContaining("Escenario");
        assertThatThrownBy(() -> Opciones.desdeArgs("--transporte=ftp")).hasMessageContaining("Transporte");
    }
}
