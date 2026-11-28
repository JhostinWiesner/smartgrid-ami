package co.edu.smartgrid.distribuida.processing;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Métricas de TelemetryProcessing (ADR 0018). Mismos nombres que el monolito con el prefijo {@code distribuido.}: timer
 * {@code distribuido.lote.procesamiento}, contador {@code distribuido.datagramas{resultado}} y
 * {@code distribuido.eventos.desconocidos} (ADR 0008). Processing no tiene servidor web: el resumen se escribe en el log
 * cada {@code SMARTGRID_METRICAS_LOG_SEG} segundos (30 por defecto) y al apagar.
 */
@Component
public class MetricasProcessing {

    private static final Logger LOG = LoggerFactory.getLogger(MetricasProcessing.class);

    private final MeterRegistry registro = new SimpleMeterRegistry();
    private final Timer tiempoLote = Timer.builder("distribuido.lote.procesamiento").register(registro);
    private final Counter aceptados = Counter.builder("distribuido.datagramas")
            .tag("resultado", "aceptado").register(registro);
    private final Counter duplicados = Counter.builder("distribuido.datagramas")
            .tag("resultado", "duplicado").register(registro);
    private final Counter desconocidos = Counter.builder("distribuido.eventos.desconocidos").register(registro);
    private ScheduledExecutorService planificador;

    public void lote(Duration duracion) {
        tiempoLote.record(duracion);
    }

    public void datagramas(int nuevos, int repetidos) {
        aceptados.increment(nuevos);
        duplicados.increment(repetidos);
    }

    public void eventosDesconocidos(int n) {
        desconocidos.increment(n);
    }

    public MeterRegistry registro() {
        return registro;
    }

    public String resumen() {
        return "lotes=" + tiempoLote.count()
                + " aceptados=" + (long) aceptados.count()
                + " duplicados=" + (long) duplicados.count()
                + " desconocidos=" + (long) desconocidos.count()
                + " lote_medio_ms=" + String.format("%.1f", tiempoLote.mean(TimeUnit.MILLISECONDS));
    }

    @PostConstruct
    void iniciar() {
        long segundos = Long.parseLong(System.getenv().getOrDefault("SMARTGRID_METRICAS_LOG_SEG", "30"));
        planificador = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "metricas-processing");
            t.setDaemon(true);
            return t;
        });
        planificador.scheduleAtFixedRate(() -> LOG.info("Métricas Processing: {}", resumen()),
                segundos, segundos, TimeUnit.SECONDS);
    }

    @PreDestroy
    void detener() {
        if (planificador != null) {
            planificador.shutdownNow();
        }
        LOG.info("Métricas Processing (final): {}", resumen());
    }
}
