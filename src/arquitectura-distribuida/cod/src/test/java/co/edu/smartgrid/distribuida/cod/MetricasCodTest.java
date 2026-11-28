package co.edu.smartgrid.distribuida.cod;

import co.edu.smartgrid.comun.topologia.Topologia;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class MetricasCodTest {

    @Test
    void elGaugeReflejaLosClientesSseAbiertos() {
        Topologia topologia = Topologia.cargar(Path.of(System.getProperty("smartgrid.data-dir", "data")));
        SseEmitterManager sse = new SseEmitterManager(new CodNetworkState(topologia));
        SimpleMeterRegistry registro = new SimpleMeterRegistry();
        new MetricasCod().clientesSse(sse).bindTo(registro);

        assertThat(registro.get("cod.sse.clientes").gauge().value()).isEqualTo(0.0);
        sse.register("op01", false, java.util.List.of("MT-01"));
        sse.register("op02", false, java.util.List.of("MT-01"));
        assertThat(registro.get("cod.sse.clientes").gauge().value()).isEqualTo(2.0);
    }
}
