package co.edu.smartgrid.distribuida.cod;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Métricas del COD (ADR 0018), visibles en {@code /actuator/metrics} solo para el administrador:
 * {@code cod.sse.clientes} es el número de navegadores con el stream SSE abierto.
 */
@Configuration
public class MetricasCod {

    @Bean
    public MeterBinder clientesSse(SseEmitterManager sse) {
        return registro -> Gauge.builder("cod.sse.clientes", sse, SseEmitterManager::activeClients)
                .description("Clientes con el stream SSE de estado abierto")
                .register(registro);
    }
}
