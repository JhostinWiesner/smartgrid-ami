package co.edu.smartgrid.distribuida.ingestion;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAdder;

/**
 * Contadores de Ingestion (ADR 0018). Ingestion es Java puro sin Spring, así que no usa Micrometer: son contadores
 * propios que se escriben en el log cada {@code SMARTGRID_METRICAS_LOG_SEG} segundos (30 por defecto) y al apagar.
 * {@code desconocidos} cuenta los datagramas aceptados con un código de evento no configurado (ADR 0008).
 */
public class ContadoresIngestion implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(ContadoresIngestion.class);

    private final LongAdder aceptados = new LongAdder();
    private final LongAdder duplicados = new LongAdder();
    private final LongAdder rechazados = new LongAdder();
    private final LongAdder desconocidos = new LongAdder();
    private final LongAdder erroresBroker = new LongAdder();
    private ScheduledExecutorService planificador;

    public void aceptado() {
        aceptados.increment();
    }

    public void duplicado() {
        duplicados.increment();
    }

    public void rechazado() {
        rechazados.increment();
    }

    public void eventoDesconocido() {
        desconocidos.increment();
    }

    public void errorBroker() {
        erroresBroker.increment();
    }

    public long aceptados() {
        return aceptados.sum();
    }

    public long duplicados() {
        return duplicados.sum();
    }

    public long rechazados() {
        return rechazados.sum();
    }

    public long desconocidos() {
        return desconocidos.sum();
    }

    public long erroresBroker() {
        return erroresBroker.sum();
    }

    public String resumen() {
        return "aceptados=" + aceptados.sum() + " duplicados=" + duplicados.sum() + " rechazados=" + rechazados.sum()
                + " desconocidos=" + desconocidos.sum() + " errores_broker=" + erroresBroker.sum();
    }

    /** Empieza a escribir el resumen en el log cada {@code segundos}. */
    public void iniciarLog(long segundos) {
        planificador = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "metricas-ingestion");
            t.setDaemon(true);
            return t;
        });
        planificador.scheduleAtFixedRate(() -> LOG.info("Métricas Ingestion: {}", resumen()),
                segundos, segundos, TimeUnit.SECONDS);
    }

    @Override
    public void close() {
        if (planificador != null) {
            planificador.shutdownNow();
        }
        LOG.info("Métricas Ingestion (final): {}", resumen());
    }
}
