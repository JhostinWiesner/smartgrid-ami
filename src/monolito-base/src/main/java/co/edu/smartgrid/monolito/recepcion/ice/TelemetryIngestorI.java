package co.edu.smartgrid.monolito.recepcion.ice;

import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.comun.modelo.RespuestaLote;
import co.edu.smartgrid.comun.modelo.RespuestaReporte;
import co.edu.smartgrid.monolito.recepcion.RecepcionService;
import co.edu.smartgrid.monolito.recepcion.SolicitudInvalida;
import com.zeroc.Ice.Current;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import smartgrid.telemetry.BatchResponse;
import smartgrid.telemetry.DatagramBatchDto;
import smartgrid.telemetry.DatagramDto;
import smartgrid.telemetry.DatagramResult;
import smartgrid.telemetry.FieldReportDto;
import smartgrid.telemetry.FieldReportResponse;
import smartgrid.telemetry.InvalidRequestException;
import smartgrid.telemetry.ServiceUnavailableException;
import smartgrid.telemetry.TelemetryIngestor;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Servant ZeroC Ice del monolito (mismo Slice que el distribuido). Es síncrono: valida, clasifica, persiste y actualiza
 * el estado en el hilo del thread pool de Ice antes de responder, sin colas (ADR 0009). Reutiliza
 * {@link RecepcionService}, el mismo servicio del endpoint HTTP.
 *
 * <p>Correspondencia (docs/contrato-datagrama.md): resultado por datagrama {@code ACCEPTED/DUPLICATE/REJECTED};
 * {@link InvalidRequestException} = rechazo permanente (lote nulo, vacío o mayor de 1000, sin {@code batchId});
 * {@link ServiceUnavailableException} = el emisor reintenta (base de datos sin respuesta, pool de conexiones agotado o
 * fallo inesperado).
 */
public class TelemetryIngestorI implements TelemetryIngestor {

    private static final Logger LOG = LoggerFactory.getLogger(TelemetryIngestorI.class);

    private final RecepcionService recepcion;

    public TelemetryIngestorI(RecepcionService recepcion) {
        this.recepcion = recepcion;
    }

    @Override
    public BatchResponse submitDatagramBatch(DatagramBatchDto batch, Current current)
            throws InvalidRequestException, ServiceUnavailableException {
        Instant recibidoEn = Instant.now();
        if (batch == null) {
            throw new InvalidRequestException("El lote no puede ser nulo");
        }
        UUID loteId = uuid(batch.batchId).orElseThrow(() -> new InvalidRequestException("batchId ausente o inválido"));
        if (batch.datagrams == null || batch.datagrams.length == 0) {
            throw new InvalidRequestException("datagrams debe ser una lista no vacía");
        }
        List<Datagrama> parseados = new ArrayList<>(batch.datagrams.length);
        List<RespuestaLote.Rechazo> malformados = new ArrayList<>();
        for (DatagramDto dto : batch.datagrams) {
            if (dto == null) {
                malformados.add(new RespuestaLote.Rechazo(null, "datagrama vacío"));
                continue;
            }
            try {
                parseados.add(aDominio(dto));
            } catch (IllegalArgumentException | DateTimeParseException e) {
                malformados.add(new RespuestaLote.Rechazo(uuid(dto.id).orElse(null), "datagrama mal formado"));
            }
        }
        try {
            return aRespuesta(recepcion.recibirDatagramas(loteId, parseados, malformados, recibidoEn));
        } catch (SolicitudInvalida e) {
            throw new InvalidRequestException(e.getMessage());
        } catch (RuntimeException e) {
            throw noDisponible(e);
        }
    }

    @Override
    public FieldReportResponse submitFieldReport(FieldReportDto dto, Current current)
            throws InvalidRequestException, ServiceUnavailableException {
        if (dto == null) {
            throw new InvalidRequestException("El reporte de campo no puede ser nulo");
        }
        ReporteCampo reporte;
        try {
            reporte = aDominio(dto);
        } catch (IllegalArgumentException | DateTimeParseException e) {
            return new FieldReportResponse(uuid(dto.id).map(UUID::toString).orElse(""), "REJECTED", "reporte mal formado");
        }
        try {
            RespuestaReporte r = recepcion.recibirReporte(reporte);
            String estado = switch (r.resultado()) {
                case "ACEPTADO" -> "ACCEPTED";
                case "DUPLICADO" -> "DUPLICATE";
                default -> "REJECTED";
            };
            return new FieldReportResponse(r.id() == null ? "" : r.id().toString(), estado,
                    r.motivo() == null ? "" : r.motivo());
        } catch (RuntimeException e) {
            throw noDisponible(e);
        }
    }

    private static ServiceUnavailableException noDisponible(RuntimeException e) {
        // incluye DataAccessResourceFailureException (base caída o pool de Hikari agotado) y TransientDataAccessException
        LOG.warn("Recepción por Ice no disponible: {}", e.toString());
        return new ServiceUnavailableException("servicio no disponible");
    }

    static BatchResponse aRespuesta(RespuestaLote r) {
        List<DatagramResult> resultados = new ArrayList<>();
        r.aceptados().forEach(id -> resultados.add(new DatagramResult(id.toString(), "ACCEPTED", "")));
        r.duplicados().forEach(id -> resultados.add(new DatagramResult(id.toString(), "DUPLICATE", "")));
        r.rechazados().forEach(x -> resultados.add(new DatagramResult(x.id() == null ? "" : x.id().toString(),
                "REJECTED", x.motivo() == null ? "" : x.motivo())));
        return new BatchResponse(r.loteId().toString(), resultados.toArray(new DatagramResult[0]));
    }

    private static Datagrama aDominio(DatagramDto dto) {
        UUID id = uuid(dto.id).orElseThrow(() -> new IllegalArgumentException("id inválido"));
        if (!Double.isFinite(dto.voltageRms) || !Double.isFinite(dto.activePowerKw)
                || !Double.isFinite(dto.accumulatedEnergyKwh)) {
            throw new IllegalArgumentException("valores numéricos no finitos");
        }
        return new Datagrama(id, dto.meterId, dto.transformerId, Instant.parse(dto.timestamp),
                BigDecimal.valueOf(dto.voltageRms), BigDecimal.valueOf(dto.activePowerKw),
                BigDecimal.valueOf(dto.accumulatedEnergyKwh), dto.eventCode, Instant.parse(dto.emittedAt));
    }

    private static ReporteCampo aDominio(FieldReportDto dto) {
        UUID id = uuid(dto.id).orElseThrow(() -> new IllegalArgumentException("id inválido"));
        return new ReporteCampo(id, dto.crewId, dto.transformerId, vacioANulo(dto.meterId), dto.fieldEventType,
                Instant.parse(dto.occurredAt), Instant.parse(dto.emittedAt), vacioANulo(dto.externalRef),
                vacioANulo(dto.originalDate) == null ? null : Instant.parse(dto.originalDate));
    }

    private static String vacioANulo(String s) {
        return (s == null || s.isBlank()) ? null : s;
    }

    private static Optional<UUID> uuid(String s) {
        if (s == null || s.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(s));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
