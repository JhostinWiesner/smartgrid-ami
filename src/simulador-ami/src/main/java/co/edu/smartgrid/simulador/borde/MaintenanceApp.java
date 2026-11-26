package co.edu.smartgrid.simulador.borde;

import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.comun.modelo.RespuestaReporte;
import co.edu.smartgrid.comun.topologia.Topologia;
import co.edu.smartgrid.simulador.generacion.Ids;
import co.edu.smartgrid.simulador.registro.RegistroEmitidos;
import co.edu.smartgrid.simulador.transporte.Transporte;
import co.edu.smartgrid.simulador.transporte.TransporteException;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.logging.Logger;

/**
 * Nodo de borde MaintenanceAPP: la aplicación de un {@link FieldTerminal} (una cuadrilla). Emite reportes de campo
 * ({@code submitOperation}) con el código del catálogo cerrado (no texto libre ni prioridad); el sistema asigna
 * categoría, prioridad y efecto.
 *
 * <p>Cada terminal tiene su propia MaintenanceApp y su propio {@link Outbox} de reportes, igual que cada Macrometer
 * tiene su TelemetrySender: el reporte se guarda ({@code persistBatch}), se envía al endpoint de reportes y se
 * reintenta con backoff hasta recibir confirmación ({@code markAck}); 4xx (salvo 408 y 429) es rechazo permanente,
 * igual que los lotes. Mientras el terminal está sin conexión (corte simulado) los reportes quedan en su outbox.
 */
public final class MaintenanceApp {

    private static final Logger LOG = Logger.getLogger(MaintenanceApp.class.getName());

    private final String cuadrillaId;
    private final Outbox<ReporteCampo> outbox;
    private final Transporte transporte;
    private final CatalogoEventosCampo catalogo;
    private final Topologia topologia;
    private final BooleanSupplier sinRed;
    private final ScheduledExecutorService ejecutor;
    private final RegistroEmitidos registro;
    private final PoliticaReintento politica;
    private final Clock reloj;
    private final long semilla;
    private final String corrida;

    MaintenanceApp(String cuadrillaId, Outbox<ReporteCampo> outbox, Transporte transporte,
                   CatalogoEventosCampo catalogo, Topologia topologia, BooleanSupplier sinRed,
                   ScheduledExecutorService ejecutor, RegistroEmitidos registro, PoliticaReintento politica,
                   Clock reloj, long semilla, String corrida) {
        this.cuadrillaId = cuadrillaId;
        this.outbox = outbox;
        this.transporte = transporte;
        this.catalogo = catalogo;
        this.topologia = topologia;
        this.sinRed = sinRed;
        this.ejecutor = ejecutor;
        this.registro = registro;
        this.politica = politica;
        this.reloj = reloj;
        this.semilla = semilla;
        this.corrida = corrida;
    }

    public String cuadrillaId() {
        return cuadrillaId;
    }

    /**
     * Crea un reporte de esta cuadrilla con id derivado de semilla + corrida + clave. {@code medidorId} y
     * {@code referenciaExterna} son opcionales.
     */
    public ReporteCampo reporte(String clave, String transformadorId, String medidorId, String tipoEventoCampo,
                                Instant ocurridoEn, String referenciaExterna) {
        return new ReporteCampo(Ids.reporte(semilla, corrida, clave), cuadrillaId, transformadorId, medidorId,
                tipoEventoCampo, ocurridoEn, reloj.instant(), referenciaExterna);
    }

    /**
     * Crea el reporte de una fila de eventos_cuadrillas.csv (ya cargada por comun) con id de esta corrida.
     * {@code ocurridoEn} es el instante simulado en que se emite (no la fecha histórica del CSV, que quedaría fuera de
     * la línea de tiempo de las lecturas); la fecha original se conserva en {@code fechaOriginal} y la referencia en
     * {@code referenciaExterna}. La fila debe ser de esta cuadrilla.
     */
    public ReporteCampo reporteDeCsv(ReporteCampo csv, Instant ocurridoEnSimulado) {
        return new ReporteCampo(Ids.reporte(semilla, corrida, "csv:" + csv.referenciaExterna()), csv.cuadrillaId(),
                csv.transformadorId(), csv.medidorId(), csv.tipoEventoCampo(), ocurridoEnSimulado, reloj.instant(),
                csv.referenciaExterna(), csv.ocurridoEn());
    }

    /** Valida el reporte (de esta cuadrilla, código del catálogo y transformador existentes), lo guarda y lo envía. */
    public void submitOperation(ReporteCampo reporte) {
        if (!cuadrillaId.equals(reporte.cuadrillaId())) {
            throw new IllegalArgumentException("El reporte es de " + reporte.cuadrillaId() + " y este terminal es "
                    + cuadrillaId);
        }
        if (catalogo.buscar(reporte.tipoEventoCampo()).isEmpty()) {
            throw new IllegalArgumentException("tipoEventoCampo fuera del catálogo: " + reporte.tipoEventoCampo());
        }
        if (!topologia.existeTransformador(reporte.transformadorId())) {
            throw new IllegalArgumentException("transformador inexistente: " + reporte.transformadorId());
        }
        registrar(reporte);
        outbox.persistBatch(reporte);
        programar(reporte, 1, 0);
    }

    /** Reportes sin confirmar en el outbox de este terminal. */
    public int pendientes() {
        return outbox.pendientes();
    }

    /** Al reiniciar, retoma los pendientes de su propio outbox. */
    public void reanudarPendientes() {
        for (ReporteCampo r : outbox.fetchPending()) {
            registrar(r);
            programar(r, 1, 0);
        }
    }

    private void registrar(ReporteCampo r) {
        String dispositivo = r.medidorId() != null ? r.medidorId() : r.transformadorId();
        registro.emitido(r.id(), dispositivo, r.tipoEventoCampo(), r.emitidoEn());
    }

    private void programar(ReporteCampo r, int intento, long retardoMs) {
        try {
            ejecutor.schedule(() -> intentar(r, intento), retardoMs, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException e) {
            LOG.fine("Ejecutor detenido; el reporte " + r.id() + " queda en el outbox");
        }
    }

    private void intentar(ReporteCampo r, int intento) {
        try {
            if (sinRed.getAsBoolean()) {
                throw new IOException("Terminal " + cuadrillaId + " sin conexión (corte de red simulado)");
            }
            RespuestaReporte resp = transporte.enviarReporte(r);
            registro.confirmado(r.id(), reloj.instant(), intento, resp.resultado());
            outbox.markAck(r.id());
        } catch (TransporteException e) {
            if (e.permanente()) {
                LOG.warning("Reporte " + r.id() + " rechazado por la ingesta: " + e.getMessage());
                registro.confirmado(r.id(), reloj.instant(), intento, "RECHAZADO");
                outbox.markAck(r.id());
            } else {
                reintentar(r, intento);
            }
        } catch (IOException | RuntimeException e) {
            reintentar(r, intento);
        }
    }

    private void reintentar(ReporteCampo r, int intento) {
        registro.actualizarIntentos(List.of(r.id()), intento);
        programar(r, intento + 1, politica.retardoMs(intento));
    }
}
