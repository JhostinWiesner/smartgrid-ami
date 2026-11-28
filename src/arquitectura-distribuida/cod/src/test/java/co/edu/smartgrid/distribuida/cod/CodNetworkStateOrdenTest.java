package co.edu.smartgrid.distribuida.cod;

import co.edu.smartgrid.comun.modelo.EstadoOperativo;
import co.edu.smartgrid.comun.topologia.Topologia;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import smartgrid.observer.ElementState;
import smartgrid.observer.StateUpdate;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tras un rebalanceo dos instancias de TelemetryProcessing pueden notificar el mismo elemento: el COD aplica un cambio
 * solo si es más nuevo (por el instante del datagrama que lo causó), con el desempate del ADR 0008.
 */
class CodNetworkStateOrdenTest {

    private CodNetworkState state;

    @BeforeEach
    void preparar() {
        state = new CodNetworkState(Topologia.cargar(Path.of(System.getProperty("smartgrid.data-dir", "data"))));
    }

    private static StateUpdate trafo(String estado, String desde, String causaId, String tipo) {
        return new StateUpdate("T-101", "MT-01", new ElementState[] {
                new ElementState("TRANSFORMADOR", "T-101", estado, desde, causaId, tipo, desde)});
    }

    @Test
    void unCambioMasNuevoReemplazaAlVigente() {
        assertThat(state.applyUpdate(trafo("CORTE", "2025-01-01T00:00:30Z", "a", "DATAGRAM"))).isTrue();
        assertThat(state.applyUpdate(trafo("NORMAL", "2025-01-01T00:01:30Z", "b", "DATAGRAM"))).isTrue();
        assertThat(state.transformador("T-101").estado()).isEqualTo(EstadoOperativo.NORMAL);
        assertThat(state.transformador("T-101").causaId()).isEqualTo("b");
    }

    @Test
    void unCambioMasViejoLlegadoTardeSeIgnora() {
        state.applyUpdate(trafo("NORMAL", "2025-01-01T00:01:30Z", "b", "DATAGRAM"));
        // la otra instancia notifica tarde el CORTE anterior
        assertThat(state.applyUpdate(trafo("CORTE", "2025-01-01T00:00:30Z", "a", "DATAGRAM"))).isFalse();
        assertThat(state.transformador("T-101").estado()).isEqualTo(EstadoOperativo.NORMAL);
        assertThat(state.transformador("T-101").causaId()).isEqualTo("b");
    }

    @Test
    void conElMismoInstanteUnDatagramaNoReemplazaPeroUnReporteSi() {
        state.applyUpdate(trafo("CORTE", "2025-01-01T00:00:30Z", "a", "DATAGRAM"));
        assertThat(state.applyUpdate(trafo("NORMAL", "2025-01-01T00:00:30Z", "b", "DATAGRAM"))).isFalse();
        assertThat(state.transformador("T-101").estado()).isEqualTo(EstadoOperativo.CORTE);

        assertThat(state.applyUpdate(trafo("ADVERTENCIA", "2025-01-01T00:00:30Z", "r", "FIELD_REPORT"))).isTrue();
        assertThat(state.transformador("T-101").estado()).isEqualTo(EstadoOperativo.ADVERTENCIA);
    }

    @Test
    void laMismaNotificacionDosVecesNoCuentaComoCambio() {
        StateUpdate u = trafo("CORTE", "2025-01-01T00:00:30Z", "a", "DATAGRAM");
        assertThat(state.applyUpdate(u)).isTrue();
        assertThat(state.applyUpdate(u)).isFalse();
    }

    @Test
    void elSnapshotDeUnaInstanciaAtrasadaNoPisaLoMasNuevo() {
        state.applyUpdate(trafo("NORMAL", "2025-01-01T00:01:30Z", "b", "DATAGRAM"));
        int aplicados = state.applySnapshot(new ElementState[] {
                new ElementState("TRANSFORMADOR", "T-101", "CORTE", "2025-01-01T00:00:30Z", "", "", ""),
                new ElementState("TRANSFORMADOR", "T-102", "CORTE", "2025-01-01T00:00:40Z", "", "", "")});
        assertThat(aplicados).isEqualTo(1);   // solo T-102, que no se tenía
        assertThat(state.transformador("T-101").estado()).isEqualTo(EstadoOperativo.NORMAL);
        assertThat(state.transformador("T-102").estado()).isEqualTo(EstadoOperativo.CORTE);
    }

    @Test
    void losProxiesSeSeparanPorComas() {
        assertThat(CodIceClient.parsear("StatePublisher:tcp -h a -p 1, StatePublisher:tcp -h b -p 2 ,,"))
                .containsExactly("StatePublisher:tcp -h a -p 1", "StatePublisher:tcp -h b -p 2");
        assertThat(CodIceClient.parsear("StatePublisher:tcp -h a -p 1")).hasSize(1);
        assertThat(CodIceClient.parsear("")).isEmpty();
    }
}
