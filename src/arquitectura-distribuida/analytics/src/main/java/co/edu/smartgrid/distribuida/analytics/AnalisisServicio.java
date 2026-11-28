package co.edu.smartgrid.distribuida.analytics;

import co.edu.smartgrid.comun.balance.AnalisisAnual;
import co.edu.smartgrid.comun.energia.PotenciaMensual;
import co.edu.smartgrid.comun.topologia.Topologia;
import co.edu.smartgrid.distribuida.analytics.CoordinadorAnalisis.Asignacion;
import co.edu.smartgrid.distribuida.analytics.CoordinadorAnalisis.Recepcion;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * ReportsCoordinator: una ejecución a la vez. Crea la ejecución en el DataWarehouse, reparte las 12 tareas, y cuando llegan los
 * 12 parciales calcula con {@link AnalisisAnual} (la lógica de {@code comun}, la misma del monolito) y guarda todo en una
 * transacción. Si una tarea falla demasiadas veces, la ejecución queda FALLIDA (ADR 0019).
 */
@Service
public class AnalisisServicio {

    /** Ya hay un análisis en curso. */
    public static class EnCurso extends RuntimeException {
        public EnCurso(UUID actual) {
            super("Ya hay un análisis en curso: " + actual);
        }
    }

    private static final Logger LOG = LoggerFactory.getLogger(AnalisisServicio.class);

    private final AnalisisRepository repo;
    private final Topologia topologia;
    private final TransactionTemplate tx;
    private final Duration plazoTarea;
    private final int maxIntentos;
    private final Clock reloj;

    private final AtomicBoolean finalizando = new AtomicBoolean();
    private final Set<String> workersConocidos = ConcurrentHashMap.newKeySet();
    private volatile CoordinadorAnalisis actual;
    private volatile UUID actualId;
    private volatile Instant inicio;

    @Autowired
    public AnalisisServicio(AnalisisRepository repo, Topologia topologia, TransactionTemplate tx,
                            @Value("${smartgrid.analytics.task-timeout-ms:120000}") long plazoMs,
                            @Value("${smartgrid.analytics.max-intentos:3}") int maxIntentos) {
        this(repo, topologia, tx, Duration.ofMillis(plazoMs), maxIntentos, Clock.systemUTC());
    }

    AnalisisServicio(AnalisisRepository repo, Topologia topologia, TransactionTemplate tx, Duration plazoTarea,
                     int maxIntentos, Clock reloj) {
        this.repo = repo;
        this.topologia = topologia;
        this.tx = tx;
        this.plazoTarea = plazoTarea;
        this.maxIntentos = maxIntentos;
        this.reloj = reloj;
    }

    /** Una ejecución que quedó EN_CURSO por una caída del coordinador no se reanuda: se marca fallida (ADR 0019). */
    @PostConstruct
    void limpiarHuerfanas() {
        int n = repo.marcarHuerfanasComoFallidas(reloj.instant());
        if (n > 0) {
            LOG.warn("{} ejecución(es) quedaron en curso por un reinicio del coordinador y se marcaron FALLIDA", n);
        }
    }

    /** Crea la ejecución y deja listas las tareas. @throws EnCurso si ya hay otra corriendo */
    public synchronized UUID iniciar() {
        if (actual != null) {
            throw new EnCurso(actualId);
        }
        UUID id = UUID.randomUUID();
        Instant ahora = reloj.instant();
        repo.crear(id, Math.max(1, workersConocidos.size()), ahora);
        finalizando.set(false);
        actualId = id;
        inicio = ahora;
        actual = new CoordinadorAnalisis(id.toString(), plazoTarea, maxIntentos, reloj);
        LOG.info("Análisis {} iniciado: {} tareas", id, actual.totalTareas());
        return id;
    }

    public boolean hayEnCurso() {
        return actual != null;
    }

    /** Id de la ejecución en curso, o cadena vacía. */
    public String ejecucionActual() {
        UUID id = actualId;
        return actual != null && id != null ? id.toString() : "";
    }

    public void registrar(String workerId) {
        workersConocidos.add(workerId);
        CoordinadorAnalisis c = actual;
        if (c != null) {
            c.registrar(workerId);
        }
    }

    /** Lecturas recorridas hasta ahora por la ejecución en curso; -1 si {@code id} no es la ejecución en curso. */
    public long lecturasEnCurso(UUID id) {
        CoordinadorAnalisis c = actual;
        return c != null && id.equals(actualId) ? c.lecturas() : -1;
    }

    public Optional<Asignacion> siguiente(String workerId) {
        CoordinadorAnalisis c = actual;
        return c == null ? Optional.empty() : c.siguiente(workerId);
    }

    public Recepcion recibir(String taskId, String ejecucion, String workerId, List<PotenciaMensual> sumas, long filas) {
        CoordinadorAnalisis c = actual;
        if (c == null) {
            throw new IllegalArgumentException("no hay un análisis en curso");
        }
        Recepcion r = c.recibir(taskId, ejecucion, workerId, sumas, filas);
        if (c.completo()) {
            finalizar(c);
        }
        return r;
    }

    public void fallo(String taskId, String ejecucion, String workerId, String razon) {
        CoordinadorAnalisis c = actual;
        if (c == null) {
            return;
        }
        c.fallo(taskId, ejecucion, workerId, razon);
        if (c.fallida() && finalizando.compareAndSet(false, true)) {
            LOG.error("Análisis {} falló: {}", actualId, c.motivoFallo());
            try {
                repo.fallar(actualId, c.motivoFallo(), reloj.instant());
            } finally {
                actual = null;
            }
        }
    }

    private void finalizar(CoordinadorAnalisis c) {
        if (!finalizando.compareAndSet(false, true)) {
            return;
        }
        UUID id = actualId;
        try {
            var potencia = c.potencia();
            AnalisisAnual.Resultado r = AnalisisAnual.calcular(topologia, potencia);
            int trabajadores = Math.max(1, c.trabajadoresQueEntregaron());
            tx.executeWithoutResult(s -> {
                repo.guardarEnergia(id, potencia);
                repo.guardarBalances(id, r.balancesTransformador());
                repo.guardarBalancesCircuito(id, r.balancesCircuito());
                for (AnalisisAnual.CriticoDetalle k : r.criticos()) {
                    repo.guardarCritico(id, k.tipo(), k.elementoId(), k.primerMes(), k.mesesAltoRiesgo());
                }
                repo.terminar(id, c.lecturas(), trabajadores, reloj.instant());
            });
            LOG.info("Análisis {} terminado: {} lecturas, {} workers, {} ms", id, c.lecturas(), trabajadores,
                    Duration.between(inicio, reloj.instant()).toMillis());
        } catch (RuntimeException e) {
            LOG.error("Análisis {} falló al guardar los resultados", id, e);
            try {
                repo.fallar(id, String.valueOf(e.getMessage()), reloj.instant());
            } catch (RuntimeException ignorada) {
                LOG.error("No se pudo registrar el fallo del análisis {}", id, ignorada);
            }
        } finally {
            actual = null;
        }
    }
}
