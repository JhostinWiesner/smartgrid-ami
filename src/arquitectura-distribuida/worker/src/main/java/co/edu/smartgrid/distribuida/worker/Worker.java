package co.edu.smartgrid.distribuida.worker;

import co.edu.smartgrid.distribuida.worker.CoordinadorRemoto.Tarea;
import co.edu.smartgrid.distribuida.worker.LectorParticion.Parcial;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * AnalyticsWorker (ADR 0019): se registra en el coordinador y repite pedir tarea, leer la partición del mes y devolver la
 * suma de potencia. Si el coordinador no responde, reintenta; si una tarea falla, lo informa y sigue con la siguiente.
 */
public final class Worker implements Runnable {

    private static final Logger LOG = LoggerFactory.getLogger(Worker.class);
    private static final int INTENTOS_ENTREGA = 3;

    private final String id;
    private final CoordinadorRemoto coordinador;
    private final LectorParticion lector;
    private final long esperaMs;
    private final AtomicInteger completadas = new AtomicInteger();
    private volatile boolean activo = true;

    public Worker(String id, CoordinadorRemoto coordinador, LectorParticion lector, long esperaMs) {
        this.id = id;
        this.coordinador = coordinador;
        this.lector = lector;
        this.esperaMs = esperaMs;
    }

    public String id() {
        return id;
    }

    public int tareasCompletadas() {
        return completadas.get();
    }

    public void detener() {
        activo = false;
    }

    @Override
    public void run() {
        registrar();
        LOG.info("Worker {} registrado; esperando tareas", id);
        while (activo) {
            try {
                Tarea t = coordinador.siguiente(id);
                if (t.hayTarea()) {
                    procesar(t);
                } else {
                    dormir(esperaMs);
                }
            } catch (RuntimeException e) {
                LOG.warn("Worker {}: el coordinador no responde ({}); reintento", id, e.toString());
                dormir(esperaMs);
            }
        }
        LOG.info("Worker {} detenido tras {} tareas", id, completadas.get());
    }

    private void registrar() {
        while (activo) {
            try {
                coordinador.registrar(id);
                return;
            } catch (RuntimeException e) {
                LOG.warn("Worker {}: no pude registrarme ({}); reintento", id, e.toString());
                dormir(esperaMs);
            }
        }
    }

    private void procesar(Tarea t) {
        long inicio = System.nanoTime();
        Parcial parcial;
        try {
            parcial = lector.leer(t.mes());
        } catch (Exception e) {
            LOG.error("Worker {}: la tarea {} falló al leer: {}", id, t.taskId(), e.toString());
            try {
                coordinador.informarFallo(t.taskId(), t.ejecucionId(), id, String.valueOf(e.getMessage()));
            } catch (RuntimeException ignorada) {
                LOG.warn("Worker {}: no pude informar el fallo de {}", id, t.taskId());
            }
            return;
        }
        for (int intento = 1; intento <= INTENTOS_ENTREGA; intento++) {
            try {
                coordinador.entregar(t.taskId(), t.ejecucionId(), id, parcial.sumas(), parcial.filas());
                completadas.incrementAndGet();
                LOG.info("Worker {}: tarea {} (mes {}) entregada, {} filas en {} ms", id, t.taskId(), t.mes(),
                        parcial.filas(), (System.nanoTime() - inicio) / 1_000_000);
                return;
            } catch (IllegalArgumentException rechazado) {
                LOG.error("Worker {}: el coordinador rechazó el resultado de {}: {}", id, t.taskId(), rechazado.getMessage());
                return;
            } catch (RuntimeException e) {
                LOG.warn("Worker {}: no pude entregar {} (intento {}): {}", id, t.taskId(), intento, e.toString());
                dormir(esperaMs);
            }
        }
        // Sin entrega, el coordinador reasigna la tarea al vencer su plazo
    }

    private void dormir(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            activo = false;
        }
    }
}
