package co.edu.smartgrid.simulador.borde;

import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.LoteDatagramas;
import co.edu.smartgrid.comun.modelo.RespuestaLote;
import co.edu.smartgrid.simulador.generacion.Ids;
import co.edu.smartgrid.simulador.registro.RegistroEmitidos;
import co.edu.smartgrid.simulador.transporte.Transporte;
import co.edu.smartgrid.simulador.transporte.TransporteException;

import java.io.IOException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Nodo de borde TelemetrySender (junto a su Macrometer): arma un lote por transformador (fragmentado si supera el
 * tamaño máximo), lo guarda en el {@link Outbox} ({@code persistBatch}), lo envía al endpoint de lotes y lo
 * reintenta con backoff hasta recibir confirmación ({@code markAck}). Tras un reinicio retoma los lotes de
 * {@code fetchPending}.
 */
public final class TelemetrySender {

    private static final Logger LOG = Logger.getLogger(TelemetrySender.class.getName());

    private final String transformadorId;
    private final long semilla;
    private final String corrida;
    private final int tamanoLote;
    private final Outbox<LoteDatagramas> outbox;
    private final Transporte transporte;
    private final BooleanSupplier sinRed;
    private final ScheduledExecutorService ejecutor;
    private final RegistroEmitidos registro;
    private final PoliticaReintento politica;
    private final Clock reloj;
    private final AtomicLong reintentos;

    /**
     * @param sinRed    true mientras el macromedidor (y por tanto todo su transformador) está sin conexión
     * @param reintentos contador compartido de reintentos (métricas)
     */
    public TelemetrySender(String transformadorId, long semilla, String corrida, int tamanoLote, Outbox<LoteDatagramas> outbox,
                           Transporte transporte,
                           BooleanSupplier sinRed, ScheduledExecutorService ejecutor, RegistroEmitidos registro,
                           PoliticaReintento politica, Clock reloj, AtomicLong reintentos) {
        this.transformadorId = transformadorId;
        this.semilla = semilla;
        this.corrida = corrida;
        this.tamanoLote = tamanoLote;
        this.outbox = outbox;
        this.transporte = transporte;
        this.sinRed = sinRed;
        this.ejecutor = ejecutor;
        this.registro = registro;
        this.politica = politica;
        this.reloj = reloj;
        this.reintentos = reintentos;
    }

    public String transformadorId() {
        return transformadorId;
    }

    /** Arma los lotes del intervalo, los persiste y programa su envío. Devuelve los lotes armados. */
    public List<LoteDatagramas> enviar(long tick, List<Datagrama> datagramas) {
        List<LoteDatagramas> lotes = new ArrayList<>();
        for (int i = 0, frag = 0; i < datagramas.size(); i += tamanoLote, frag++) {
            List<Datagrama> parte = datagramas.subList(i, Math.min(datagramas.size(), i + tamanoLote));
            LoteDatagramas lote = new LoteDatagramas(Ids.lote(semilla, corrida, transformadorId, tick, frag),
                    reloj.instant(), parte);
            for (Datagrama d : parte) {
                registro.emitido(d.id(), d.medidorId(), d.codigoEvento(), d.emitidoEn());
            }
            outbox.persistBatch(lote);
            lotes.add(lote);
            programar(lote, 1, 0);
        }
        return lotes;
    }

    /** Lotes sin confirmar en el outbox de este Macrometer. */
    public int pendientes() {
        return outbox.pendientes();
    }

    /** Al reiniciar, retoma los pendientes de su propio outbox. */
    public void reanudarPendientes() {
        outbox.fetchPending().forEach(this::reanudar);
    }

    /** Retoma un lote que quedó pendiente en el outbox (reinicio). Sus datagramas conservan su emitidoEn original. */
    public void reanudar(LoteDatagramas lote) {
        for (Datagrama d : lote.datagramas()) {
            registro.emitido(d.id(), d.medidorId(), d.codigoEvento(), d.emitidoEn());
        }
        programar(lote, 1, 0);
    }

    private void programar(LoteDatagramas lote, int intento, long retardoMs) {
        try {
            ejecutor.schedule(() -> intentar(lote, intento), retardoMs, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException e) {
            LOG.fine("Ejecutor detenido; el lote " + lote.loteId() + " queda en el outbox");
        }
    }

    private void intentar(LoteDatagramas lote, int intento) {
        try {
            if (sinRed.getAsBoolean()) {
                throw new IOException("Sin conexión (corte de red simulado)");
            }
            resolver(lote, transporte.enviarLote(lote), intento);
        } catch (TransporteException e) {
            if (e.permanente()) {
                LOG.log(Level.WARNING, "Lote {0} rechazado por la ingesta: {1}", new Object[] {lote.loteId(), e.getMessage()});
                confirmarTodo(lote, intento, "RECHAZADO");
            } else {
                reintentar(lote, intento);
            }
        } catch (IOException | RuntimeException e) {
            reintentar(lote, intento);
        }
    }

    private void resolver(LoteDatagramas lote, RespuestaLote r, int intento) {
        Set<UUID> aceptados = new HashSet<>(r.aceptados());
        Set<UUID> duplicados = new HashSet<>(r.duplicados());
        Set<UUID> rechazados = new HashSet<>();
        r.rechazados().forEach(x -> rechazados.add(x.id()));
        for (Datagrama d : lote.datagramas()) {
            if (!aceptados.contains(d.id()) && !duplicados.contains(d.id()) && !rechazados.contains(d.id())) {
                reintentar(lote, intento);   // respuesta incompleta: reenvío (la ingesta es idempotente)
                return;
            }
        }
        var ahora = reloj.instant();
        for (Datagrama d : lote.datagramas()) {
            String resultado = aceptados.contains(d.id()) ? "ACEPTADO" : duplicados.contains(d.id()) ? "DUPLICADO" : "RECHAZADO";
            registro.confirmado(d.id(), ahora, intento, resultado);
        }
        outbox.markAck(lote.loteId());
    }

    private void confirmarTodo(LoteDatagramas lote, int intento, String resultado) {
        var ahora = reloj.instant();
        for (Datagrama d : lote.datagramas()) {
            registro.confirmado(d.id(), ahora, intento, resultado);
        }
        outbox.markAck(lote.loteId());
    }

    private void reintentar(LoteDatagramas lote, int intento) {
        reintentos.incrementAndGet();
        registro.actualizarIntentos(lote.datagramas().stream().map(Datagrama::id).toList(), intento);
        programar(lote, intento + 1, politica.retardoMs(intento));
    }
}
