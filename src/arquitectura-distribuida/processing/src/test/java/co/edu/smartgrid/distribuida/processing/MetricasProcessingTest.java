package co.edu.smartgrid.distribuida.processing;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class MetricasProcessingTest {

    @Test
    void cuentaDatagramasEventosDesconocidosYTiempoDeLote() {
        MetricasProcessing m = new MetricasProcessing();
        m.lote(Duration.ofMillis(40));
        m.lote(Duration.ofMillis(60));
        m.datagramas(7, 3);
        m.datagramas(1, 0);
        m.eventosDesconocidos(2);

        assertThat(m.registro().get("distribuido.datagramas").tag("resultado", "aceptado").counter().count())
                .isEqualTo(8.0);
        assertThat(m.registro().get("distribuido.datagramas").tag("resultado", "duplicado").counter().count())
                .isEqualTo(3.0);
        assertThat(m.registro().get("distribuido.eventos.desconocidos").counter().count()).isEqualTo(2.0);
        var timer = m.registro().get("distribuido.lote.procesamiento").timer();
        assertThat(timer.count()).isEqualTo(2);
        assertThat(timer.totalTime(TimeUnit.MILLISECONDS)).isEqualTo(100.0);
    }

    @Test
    void elResumenListaLosContadoresParaElLog() {
        MetricasProcessing m = new MetricasProcessing();
        m.datagramas(5, 1);
        m.eventosDesconocidos(1);
        assertThat(m.resumen()).contains("aceptados=5", "duplicados=1", "desconocidos=1", "lotes=0");
    }
}
