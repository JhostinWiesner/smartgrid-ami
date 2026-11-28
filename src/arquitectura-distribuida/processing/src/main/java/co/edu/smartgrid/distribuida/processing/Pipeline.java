package co.edu.smartgrid.distribuida.processing;

import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.comun.estado.EstadoDispositivo;
import co.edu.smartgrid.comun.estado.EventoCampo;
import co.edu.smartgrid.comun.estado.InterpretacionEvento;
import co.edu.smartgrid.comun.estado.ReglasEstado;
import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.EstadoOperativo;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.comun.topologia.Topologia;
import co.edu.smartgrid.distribuida.broker.KafkaEvents.FieldReportEvent;
import co.edu.smartgrid.distribuida.broker.KafkaEvents.TelemetryBatchEvent;
import co.edu.smartgrid.distribuida.processing.PersistenceAPI.FilaCambio;
import co.edu.smartgrid.distribuida.processing.PersistenceAPI.FilaEstado;
import co.edu.smartgrid.distribuida.processing.PersistenceAPI.FilaEvento;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import smartgrid.observer.ElementState;
import smartgrid.observer.StateUpdate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

/**
 * Pipeline de procesamiento operativo en etapas explícitas, conservando exactamente las reglas, el orden semántico
 * y los resultados del monolito ({@code ProcesadorLote} + {@code CriticalEventManager}).
 */
@Service
public class Pipeline {

    /** Transición que causó un cambio: id, instante de la medición, emisión y tipo (DATAGRAM o FIELD_REPORT). */
    private record Transicion(UUID causaId, Instant ts, Instant emitidoEn, String tipo) { }

    private final PersistenceAPI persistence;
    private final ReglasEstado reglas;
    private final CatalogoEventosCampo catalogo;
    private final Topologia topologia;
    private final NetworkStateCache cache;
    private final ElementLocks locks;
    private final StatePublisher publisher;
    private final MetricasProcessing metricas;

    public Pipeline(PersistenceAPI persistence, ReglasEstado reglas, CatalogoEventosCampo catalogo,
                    Topologia topologia, NetworkStateCache cache, ElementLocks locks, StatePublisher publisher,
                    MetricasProcessing metricas) {
        this.persistence = persistence;
        this.reglas = reglas;
        this.catalogo = catalogo;
        this.topologia = topologia;
        this.cache = cache;
        this.locks = locks;
        this.publisher = publisher;
        this.metricas = metricas;
    }

    /** Procesa un evento de lote de telemetría con locks por transformador y transacción. */
    public Set<UUID> processTelemetryBatch(TelemetryBatchEvent event) {
        if (event == null || event.datagramas() == null || event.datagramas().isEmpty()) {
            return Set.of();
        }
        Set<String> transformadores = new TreeSet<>();
        event.datagramas().forEach(d -> transformadores.add(d.transformadorId()));
        long inicio = System.nanoTime();
        Set<UUID> insertados = withLocks(transformadores, () -> executeBatchTransaction(event));
        // Se cuenta al terminar la transaccion: si hace rollback y Kafka reentrega, no se cuenta dos veces
        metricas.lote(java.time.Duration.ofNanos(System.nanoTime() - inicio));
        metricas.datagramas(insertados.size(), event.datagramas().size() - insertados.size());
        return insertados;
    }

    /** Procesa un evento de reporte de campo con lock del transformador y transacción. */
    public boolean processFieldReport(FieldReportEvent event) {
        if (event == null || event.reporte() == null) {
            return false;
        }
        ReporteCampo reporte = event.reporte();
        EventoCampo tipoEvento = catalogo.buscar(reporte.tipoEventoCampo())
                .orElseThrow(() -> new IllegalArgumentException("Evento de campo desconocido: " + reporte.tipoEventoCampo()));
        return withLocks(Set.of(reporte.transformadorId()), () -> executeReportTransaction(reporte, tipoEvento));
    }

    @Transactional
    protected Set<UUID> executeBatchTransaction(TelemetryBatchEvent event) {
        // Etapa 2: inserción idempotente
        Set<UUID> insertedIds = persistence.insertNewReadings(event.loteId(), event.recibidoEn(), event.datagramas());
        Set<UUID> seen = new HashSet<>();
        List<Datagrama> nuevos = new ArrayList<>();
        for (Datagrama d : event.datagramas()) {
            if (insertedIds.contains(d.id()) && seen.add(d.id())) {
                nuevos.add(d);
            }
        }
        if (nuevos.isEmpty()) {
            return insertedIds;
        }

        // Etapas 3, 4 y 5: interpretación, propagación y persistencia
        List<FilaEvento> eventos = new ArrayList<>();
        List<FilaEstado> estados = new ArrayList<>();
        List<FilaCambio> cambios = new ArrayList<>();
        List<Runnable> afterCommitCache = new ArrayList<>();
        List<StateUpdate> afterCommitNotifications = new ArrayList<>();
        Map<String, NetworkStateCache.CalculoCircuito> circuitosDelTrabajo = new HashMap<>();
        int[] desconocidos = {0};
        afterCommitCache.add(() -> metricas.eventosDesconocidos(desconocidos[0]));

        Map<String, List<Datagrama>> porTransformador = nuevos.stream()
                .collect(Collectors.groupingBy(Datagrama::transformadorId, TreeMap::new, Collectors.toList()));

        for (var entrada : porTransformador.entrySet()) {
            String transformadorId = entrada.getKey();
            Map<String, EstadoDispositivo> nuevosEstados = new HashMap<>();
            List<Transicion> transiciones = new ArrayList<>();
            Map<String, List<Datagrama>> porDispositivo = entrada.getValue().stream()
                    .collect(Collectors.groupingBy(Datagrama::medidorId));

            for (var d : porDispositivo.entrySet()) {
                String dispositivoId = d.getKey();
                List<Datagrama> orden = new ArrayList<>(d.getValue());
                orden.sort(Comparator.comparing(Datagrama::timestamp).thenComparing(Datagrama::emitidoEn));
                EstadoDispositivo original = cache.dispositivo(dispositivoId);
                EstadoDispositivo actual = original;
                for (Datagrama dg : orden) {
                    EstadoOperativo antes = reglas.efectivo(actual);
                    InterpretacionEvento i = reglas.interpretar(dg.codigoEvento());
                    actual = reglas.aplicarDatagrama(actual, dg.codigoEvento(), dg.timestamp());
                    EstadoOperativo despues = reglas.efectivo(actual);
                    if (i.desconocido()) {
                        desconocidos[0]++;
                    }
                    if (i.desconocido() || i.estado().orElseThrow() != EstadoOperativo.NORMAL) {
                        eventos.add(new FilaEvento(dg.id(), "DATAGRAMA", dispositivoId, transformadorId,
                                i.codigoRegistrado(), i.desconocido(), i.categoria().orElse(null),
                                i.prioridad().orElse(ReglasEstado.PRIORIDAD_CODIGO_DESCONOCIDO),
                                despues.name(), null, null, dg.timestamp()));
                    }
                    if (antes != despues) {
                        cambios.add(new FilaCambio(NetworkStateCache.DISPOSITIVO, dispositivoId,
                                antes.name(), despues.name(), dg.id(), dg.timestamp()));
                        transiciones.add(new Transicion(dg.id(), dg.timestamp(), dg.emitidoEn(), "DATAGRAM"));
                    }
                }
                nuevosEstados.put(dispositivoId, actual);
                appendDeviceStateIfChanged(estados, dispositivoId, original, actual,
                        orden.get(orden.size() - 1).timestamp());
            }

            Transicion ultima = transiciones.stream().max(Comparator.comparing(Transicion::ts)).orElse(null);
            propagateTransformerAndCircuit(transformadorId, nuevosEstados, ultima,
                    entrada.getValue().get(0).timestamp(), estados, cambios, circuitosDelTrabajo,
                    afterCommitCache, afterCommitNotifications);
        }

        persistence.insertEvents(eventos);
        persistence.saveStates(estados);
        persistence.recordStateChanges(cambios);
        registerAfterCommit(afterCommitCache, afterCommitNotifications);

        return insertedIds;
    }

    @Transactional
    protected boolean executeReportTransaction(ReporteCampo reporte, EventoCampo evento) {
        String transformadorId = reporte.transformadorId();
        String objetivo = reporte.medidorId() != null ? reporte.medidorId()
                : topologia.transformador(transformadorId).macromedidorId();
        EstadoDispositivo original = cache.dispositivo(objetivo);
        EstadoDispositivo actual = reglas.aplicarReporte(original, evento, reporte.ocurridoEn());
        EstadoOperativo antes = reglas.efectivo(original);
        EstadoOperativo despues = reglas.efectivo(actual);

        boolean nuevo = persistence.insertEventIfNew(new FilaEvento(reporte.id(), "REPORTE_CAMPO",
                reporte.medidorId(), transformadorId, evento.codigo(), false, evento.categoria(),
                evento.prioridad(), despues.name(), reporte.cuadrillaId(), reporte.referenciaExterna(),
                reporte.ocurridoEn()));
        if (!nuevo) {
            return false;
        }

        List<FilaEstado> estados = new ArrayList<>();
        List<FilaCambio> cambios = new ArrayList<>();
        List<Runnable> afterCommitCache = new ArrayList<>();
        List<StateUpdate> afterCommitNotifications = new ArrayList<>();
        Map<String, NetworkStateCache.CalculoCircuito> circuitosDelTrabajo = new HashMap<>();

        Transicion transicion = null;
        if (antes != despues) {
            cambios.add(new FilaCambio(NetworkStateCache.DISPOSITIVO, objetivo, antes.name(),
                    despues.name(), reporte.id(), reporte.ocurridoEn()));
            transicion = new Transicion(reporte.id(), reporte.ocurridoEn(), reporte.emitidoEn(), "FIELD_REPORT");
        }
        appendDeviceStateIfChanged(estados, objetivo, original, actual, reporte.ocurridoEn());
        propagateTransformerAndCircuit(transformadorId, Map.of(objetivo, actual), transicion,
                reporte.ocurridoEn(), estados, cambios, circuitosDelTrabajo, afterCommitCache,
                afterCommitNotifications);

        persistence.saveStates(estados);
        persistence.recordStateChanges(cambios);
        registerAfterCommit(afterCommitCache, afterCommitNotifications);
        return true;
    }

    private void propagateTransformerAndCircuit(String transformadorId,
                                                Map<String, EstadoDispositivo> nuevosEstados,
                                                Transicion ultima,
                                                Instant desdeSinCambio,
                                                List<FilaEstado> estados,
                                                List<FilaCambio> cambios,
                                                Map<String, NetworkStateCache.CalculoCircuito> circuitosDelTrabajo,
                                                List<Runnable> afterCommitCache,
                                                List<StateUpdate> afterCommitNotifications) {
        Instant desde = ultima != null ? ultima.ts() : desdeSinCambio;
        var calculoT = cache.calcularTransformador(transformadorId, nuevosEstados, desde);
        NetworkStateCache.CalculoCircuito calculoC = null;
        String circuitoId = topologia.transformador(transformadorId).circuitoId();
        List<ElementState> changedElements = new ArrayList<>();

        if (calculoT.cambia()) {
            lockCircuitForTransaction(circuitoId);
            calculoC = cache.calcularCircuito(circuitoId, calculoT.anterior(), calculoT.nuevo(), desde,
                    circuitosDelTrabajo.get(circuitoId));
            circuitosDelTrabajo.put(circuitoId, calculoC);

            estados.add(new FilaEstado(NetworkStateCache.TRANSFORMADOR, transformadorId,
                    calculoT.nuevo().name(), EstadoOperativo.NORMAL.name(), desde));
            cambios.add(new FilaCambio(NetworkStateCache.TRANSFORMADOR, transformadorId,
                    calculoT.anterior().name(), calculoT.nuevo().name(), ultima.causaId(), desde));
            changedElements.add(new ElementState(NetworkStateCache.TRANSFORMADOR, transformadorId,
                    calculoT.nuevo().name(), desde.toString(), ultima.causaId().toString(), ultima.tipo(),
                    ultima.emitidoEn().toString()));

            if (calculoC.cambia()) {
                estados.add(new FilaEstado(NetworkStateCache.CIRCUITO, circuitoId,
                        calculoC.nuevo().name(), EstadoOperativo.NORMAL.name(), desde));
                cambios.add(new FilaCambio(NetworkStateCache.CIRCUITO, circuitoId,
                        calculoC.anterior().name(), calculoC.nuevo().name(), ultima.causaId(), desde));
                changedElements.add(new ElementState(NetworkStateCache.CIRCUITO, circuitoId,
                        calculoC.nuevo().name(), desde.toString(), ultima.causaId().toString(), ultima.tipo(),
                        ultima.emitidoEn().toString()));
            }
        }
        final var cT = calculoT;
        final var cC = calculoC;
        afterCommitCache.add(() -> cache.aplicar(cT, cC));
        if (!changedElements.isEmpty()) {
            afterCommitNotifications.add(new StateUpdate(transformadorId, circuitoId,
                    changedElements.toArray(new ElementState[0])));
        }
    }

    private void appendDeviceStateIfChanged(List<FilaEstado> estados, String dispositivoId,
                                            EstadoDispositivo original, EstadoDispositivo actual,
                                            Instant ultimoTs) {
        boolean cambioEfectivo = reglas.efectivo(original) != reglas.efectivo(actual);
        if (cambioEfectivo || original.persistente() != actual.persistente()) {
            Instant desde = actual.vigenteDesde() != null ? actual.vigenteDesde() : ultimoTs;
            estados.add(new FilaEstado(NetworkStateCache.DISPOSITIVO, dispositivoId,
                    reglas.efectivo(actual).name(), actual.persistente().name(), desde));
        }
    }

    private void registerAfterCommit(List<Runnable> cacheUpdates, List<StateUpdate> notifications) {
        Runnable runAll = () -> {
            cacheUpdates.forEach(Runnable::run);
            // Etapa 6: publicación Observer después del commit
            notifications.forEach(publisher::notifyStateChanges);
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    runAll.run();
                }
            });
        } else {
            runAll.run();
        }
    }

    private void lockCircuitForTransaction(String circuitoId) {
        ReentrantLock lock = locks.circuito(circuitoId);
        lock.lock();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    lock.unlock();
                }
            });
        } else {
            lock.unlock();
        }
    }

    private <T> T withLocks(Set<String> transformadores, java.util.function.Supplier<T> work) {
        List<ReentrantLock> acquired = new ArrayList<>();
        try {
            for (String t : transformadores) {
                ReentrantLock lock = locks.transformador(t);
                lock.lock();
                acquired.add(lock);
            }
            return work.get();
        } finally {
            for (int i = acquired.size() - 1; i >= 0; i--) {
                acquired.get(i).unlock();
            }
        }
    }
}
