package co.edu.smartgrid.monolito.eventos;

import co.edu.smartgrid.comun.estado.EstadoDispositivo;
import co.edu.smartgrid.comun.estado.EventoCampo;
import co.edu.smartgrid.comun.estado.InterpretacionEvento;
import co.edu.smartgrid.comun.estado.ReglasEstado;
import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.EstadoOperativo;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.comun.topologia.Topologia;
import co.edu.smartgrid.monolito.estado.BloqueosPorElemento;
import co.edu.smartgrid.monolito.estado.CurrentStatusCache;
import co.edu.smartgrid.monolito.persistencia.EstadoRepository;
import co.edu.smartgrid.monolito.persistencia.EstadoRepository.FilaCambio;
import co.edu.smartgrid.monolito.persistencia.EstadoRepository.FilaEstado;
import co.edu.smartgrid.monolito.persistencia.EventoRepository;
import co.edu.smartgrid.monolito.persistencia.EventoRepository.FilaEvento;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * CriticalEventManager: interpreta los eventos con las reglas de {@code comun} (códigos, retención) y mantiene el estado
 * de dispositivos, transformadores y circuitos. Se ejecuta dentro de la transacción del lote o del reporte, con los
 * locks de los transformadores ya tomados por quien lo llama.
 *
 * <p>Solo los códigos de estado distinto de NORMAL (y los desconocidos) van a {@code operacion.evento}, igual que todos
 * los reportes de campo. El estado se escribe en {@code estado_actual} y {@code cambio_estado} solo cuando cambia, y la
 * {@link CurrentStatusCache} se actualiza después del commit.
 */
@Component
public class CriticalEventManager {

    /** Un dispositivo cambió de estado efectivo por un datagrama o un reporte. */
    private record Transicion(UUID causaId, Instant ts, Instant emitidoEn) { }

    /** Lo que una transacción escribirá en la base y aplicará a la caché al confirmarse. */
    private final class Trabajo {
        final List<FilaEvento> eventos = new ArrayList<>();
        final List<FilaEstado> estados = new ArrayList<>();
        final List<FilaCambio> cambios = new ArrayList<>();
        final List<Runnable> alConfirmar = new ArrayList<>();
        final Map<String, CurrentStatusCache.CalculoCircuito> circuitosDelTrabajo = new HashMap<>();

        /**
         * Propaga a transformador y circuito el efecto de nuevos estados de dispositivos de un transformador.
         *
         * @param ultima última transición de dispositivo causante (nula si ningún dispositivo cambió de estado efectivo)
         * @param desdeSinCambio instante a usar si no hubo transición
         */
        void propagar(String transformadorId, Map<String, EstadoDispositivo> nuevosEstados, Transicion ultima,
                      Instant desdeSinCambio) {
            Instant desde = ultima != null ? ultima.ts() : desdeSinCambio;
            String causaId = ultima != null ? ultima.causaId().toString() : null;
            Instant causaEmitidoEn = ultima != null ? ultima.emitidoEn() : null;
            var calculoT = cache.calcularTransformador(transformadorId, nuevosEstados, desde, causaId, causaEmitidoEn);
            CurrentStatusCache.CalculoCircuito calculoC = null;
            if (calculoT.cambia()) {
                String circuitoId = topologia.transformador(transformadorId).circuitoId();
                tomarLockDelCircuito(circuitoId);
                calculoC = cache.calcularCircuito(circuitoId, calculoT.anterior(), calculoT.nuevo(), desde, causaId,
                        causaEmitidoEn, circuitosDelTrabajo.get(circuitoId));
                circuitosDelTrabajo.put(circuitoId, calculoC);
                estados.add(new FilaEstado(EstadoRepository.TRANSFORMADOR, transformadorId, calculoT.nuevo().name(),
                        EstadoOperativo.NORMAL.name(), desde));
                cambios.add(new FilaCambio(EstadoRepository.TRANSFORMADOR, transformadorId, calculoT.anterior().name(),
                        calculoT.nuevo().name(), ultima.causaId(), desde));
                if (calculoC.cambia()) {
                    estados.add(new FilaEstado(EstadoRepository.CIRCUITO, circuitoId, calculoC.nuevo().name(),
                            EstadoOperativo.NORMAL.name(), desde));
                    cambios.add(new FilaCambio(EstadoRepository.CIRCUITO, circuitoId, calculoC.anterior().name(),
                            calculoC.nuevo().name(), ultima.causaId(), desde));
                }
            }
            final var cT = calculoT;
            final var cC = calculoC;
            alConfirmar.add(() -> cache.aplicar(cT, cC));
        }

        /** Escribe y deja registrada la actualización de la caché para después del commit. */
        void confirmar() {
            CriticalEventManager.this.eventos.insertar(eventos);
            CriticalEventManager.this.estados.guardar(estados);
            CriticalEventManager.this.estados.registrarCambios(cambios);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    alConfirmar.forEach(Runnable::run);
                }
            });
        }
    }

    private final ReglasEstado reglas;
    private final Topologia topologia;
    private final CurrentStatusCache cache;
    private final BloqueosPorElemento bloqueos;
    private final EventoRepository eventos;
    private final EstadoRepository estados;
    private final Counter desconocidos;

    public CriticalEventManager(ReglasEstado reglas, Topologia topologia, CurrentStatusCache cache,
                                BloqueosPorElemento bloqueos, EventoRepository eventos, EstadoRepository estados,
                                MeterRegistry metricas) {
        this.reglas = reglas;
        this.topologia = topologia;
        this.cache = cache;
        this.bloqueos = bloqueos;
        this.eventos = eventos;
        this.estados = estados;
        // ADR 0008: un código de evento no configurado se cuenta (no se rechaza)
        this.desconocidos = Counter.builder("monolito.eventos.desconocidos").register(metricas);
    }

    /**
     * Procesa los datagramas NUEVOS (no duplicados) del lote. Requiere una transacción activa y los locks de los
     * transformadores involucrados.
     */
    public void procesarDatagramas(List<Datagrama> nuevos) {
        Trabajo t = new Trabajo();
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
                        desconocidos.increment();
                    }
                    if (i.desconocido() || i.estado().orElseThrow() != EstadoOperativo.NORMAL) {
                        t.eventos.add(new FilaEvento(dg.id(), "DATAGRAMA", dispositivoId, transformadorId,
                                i.codigoRegistrado(), i.desconocido(), i.categoria().orElse(null),
                                i.prioridad().orElse(ReglasEstado.PRIORIDAD_CODIGO_DESCONOCIDO), despues.name(), null,
                                null, dg.timestamp()));
                    }
                    if (antes != despues) {
                        t.cambios.add(new FilaCambio(EstadoRepository.DISPOSITIVO, dispositivoId, antes.name(),
                                despues.name(), dg.id(), dg.timestamp()));
                        transiciones.add(new Transicion(dg.id(), dg.timestamp(), dg.emitidoEn()));
                    }
                }
                nuevosEstados.put(dispositivoId, actual);
                guardarSiCambio(t, dispositivoId, original, actual, orden.get(orden.size() - 1).timestamp());
            }
            Transicion ultima = transiciones.stream().max(Comparator.comparing(Transicion::ts)).orElse(null);
            t.propagar(transformadorId, nuevosEstados, ultima, entrada.getValue().get(0).timestamp());
        }
        t.confirmar();
    }

    /**
     * Procesa un reporte de campo del catálogo (ya validado). El evento se registra de forma idempotente por el id del
     * reporte; si ya existía, no se hace nada más. El estado del reporte se aplica al medidor indicado o, si no hay, al
     * macromedidor del transformador; con la retención del código (ADR 0008).
     *
     * @return true si el reporte era nuevo; false si era un duplicado
     */
    public boolean procesarReporte(ReporteCampo reporte, EventoCampo evento) {
        String transformadorId = reporte.transformadorId();
        String objetivo = reporte.medidorId() != null ? reporte.medidorId()
                : topologia.transformador(transformadorId).macromedidorId();
        EstadoDispositivo original = cache.dispositivo(objetivo);
        EstadoDispositivo actual = reglas.aplicarReporte(original, evento, reporte.ocurridoEn());
        EstadoOperativo antes = reglas.efectivo(original);
        EstadoOperativo despues = reglas.efectivo(actual);

        boolean nuevo = eventos.insertarSiNuevo(new FilaEvento(reporte.id(), "REPORTE_CAMPO", reporte.medidorId(),
                transformadorId, evento.codigo(), false, evento.categoria(), evento.prioridad(), despues.name(),
                reporte.cuadrillaId(), reporte.referenciaExterna(), reporte.ocurridoEn()));
        if (!nuevo) {
            return false;
        }
        Trabajo t = new Trabajo();
        Transicion transicion = null;
        if (antes != despues) {
            t.cambios.add(new FilaCambio(EstadoRepository.DISPOSITIVO, objetivo, antes.name(), despues.name(),
                    reporte.id(), reporte.ocurridoEn()));
            transicion = new Transicion(reporte.id(), reporte.ocurridoEn(), reporte.emitidoEn());
        }
        guardarSiCambio(t, objetivo, original, actual, reporte.ocurridoEn());
        t.propagar(transformadorId, Map.of(objetivo, actual), transicion, reporte.ocurridoEn());
        t.confirmar();
        return true;
    }

    private void guardarSiCambio(Trabajo t, String dispositivoId, EstadoDispositivo original, EstadoDispositivo actual,
                                 Instant ultimoTs) {
        boolean cambioEfectivo = reglas.efectivo(original) != reglas.efectivo(actual);
        if (cambioEfectivo || original.persistente() != actual.persistente()) {
            Instant desde = actual.vigenteDesde() != null ? actual.vigenteDesde() : ultimoTs;
            t.estados.add(new FilaEstado(EstadoRepository.DISPOSITIVO, dispositivoId, reglas.efectivo(actual).name(),
                    actual.persistente().name(), desde));
        }
    }

    /** Toma el lock del circuito y lo suelta al terminar la transacción (después de actualizar la caché). */
    private void tomarLockDelCircuito(String circuitoId) {
        var lock = bloqueos.circuito(circuitoId);
        lock.lock();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                lock.unlock();
            }
        });
    }
}
