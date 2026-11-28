package co.edu.smartgrid.distribuida.ingestion;

import co.edu.smartgrid.comun.estado.ReglasEstado;
import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.LoteDatagramas;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import smartgrid.telemetry.BatchResponse;
import smartgrid.telemetry.DatagramBatchDto;
import smartgrid.telemetry.DatagramDto;
import smartgrid.telemetry.DatagramResult;
import smartgrid.telemetry.FieldReportDto;
import smartgrid.telemetry.FieldReportResponse;
import smartgrid.telemetry.InvalidRequestException;
import smartgrid.telemetry.ServiceUnavailableException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * IngestionProxy: fachada que desacopla el transporte Ice de la validación, la deduplicación idempotente y la
 * publicación en Kafka. Conserva exactamente la semántica de respuesta del monolito.
 */
public class IngestionProxy {

    private final DatagramBatchValidator validator;
    private final IdempotentReceiver idempotentReceiver;
    private final EventProducer producer;
    private final ReglasEstado reglas;
    private final ContadoresIngestion contadores = new ContadoresIngestion();

    public IngestionProxy(DatagramBatchValidator validator, IdempotentReceiver idempotentReceiver,
                          EventProducer producer, ReglasEstado reglas) {
        this.validator = validator;
        this.idempotentReceiver = idempotentReceiver;
        this.producer = producer;
        this.reglas = reglas;
    }

    public ContadoresIngestion contadores() {
        return contadores;
    }

    public BatchResponse ingestBatch(DatagramBatchDto batch, Instant receivedAt)
            throws InvalidRequestException, ServiceUnavailableException {
        if (batch == null) {
            throw new InvalidRequestException("El lote no puede ser nulo");
        }
        UUID batchId = parseUuid(batch.batchId)
                .orElseThrow(() -> new InvalidRequestException("batchId ausente o inválido"));
        if (batch.datagrams == null || batch.datagrams.length == 0) {
            throw new InvalidRequestException("datagrams debe ser una lista no vacía");
        }
        if (batch.datagrams.length > LoteDatagramas.TAMANO_MAXIMO) {
            throw new InvalidRequestException("El lote tiene " + batch.datagrams.length
                    + " datagramas; el máximo es " + LoteDatagramas.TAMANO_MAXIMO);
        }

        List<DatagramResult> results = new ArrayList<>(batch.datagrams.length);
        List<Datagrama> toPublish = new ArrayList<>();

        for (DatagramDto dto : batch.datagrams) {
            if (dto == null) {
                results.add(new DatagramResult("", "REJECTED", "datagrama vacío"));
                contadores.rechazado();
                continue;
            }
            Datagrama dg;
            try {
                dg = toDomain(dto);
            } catch (IllegalArgumentException | DateTimeParseException e) {
                String safeId = parseUuid(dto.id).map(UUID::toString).orElse("");
                results.add(new DatagramResult(safeId, "REJECTED", "datagrama mal formado: " + e.getMessage()));
                contadores.rechazado();
                continue;
            }

            Optional<String> reason = validator.validateDatagram(dg);
            if (reason.isPresent()) {
                results.add(new DatagramResult(dg.id().toString(), "REJECTED", reason.get()));
                contadores.rechazado();
                continue;
            }

            if (!idempotentReceiver.markIfNew(dg.id())) {
                results.add(new DatagramResult(dg.id().toString(), "DUPLICATE", ""));
                contadores.duplicado();
                continue;
            }

            toPublish.add(dg);
            results.add(new DatagramResult(dg.id().toString(), "ACCEPTED", ""));
        }

        if (!toPublish.isEmpty()) {
            try {
                publishGrouped(batchId, receivedAt, toPublish);
            } catch (ServiceUnavailableException e) {
                // Sin publicar no quedan registrados: el reintento del emisor no debe verse como duplicado
                toPublish.forEach(d -> idempotentReceiver.forget(d.id()));
                throw e;
            }
            for (Datagrama d : toPublish) {
                contadores.aceptado();
                if (reglas.interpretar(d.codigoEvento()).desconocido()) {
                    contadores.eventoDesconocido();
                }
            }
        }

        return new BatchResponse(batchId.toString(), results.toArray(new DatagramResult[0]));
    }

    public FieldReportResponse ingestFieldReport(FieldReportDto dto, Instant receivedAt)
            throws InvalidRequestException, ServiceUnavailableException {
        if (dto == null) {
            throw new InvalidRequestException("El reporte de campo no puede ser nulo");
        }
        ReporteCampo report;
        try {
            report = toDomainReport(dto);
        } catch (IllegalArgumentException | DateTimeParseException e) {
            String safeId = parseUuid(dto.id).map(UUID::toString).orElse("");
            return new FieldReportResponse(safeId, "REJECTED", "reporte mal formado: " + e.getMessage());
        }

        Optional<String> reason = validator.validateFieldReport(report);
        if (reason.isPresent()) {
            return new FieldReportResponse(report.id().toString(), "REJECTED", reason.get());
        }

        if (!idempotentReceiver.markIfNew(report.id())) {
            return new FieldReportResponse(report.id().toString(), "DUPLICATE", "");
        }

        try {
            producer.publishFieldReport(receivedAt, report);
        } catch (KafkaEventProducer.BrokerUnavailableException e) {
            idempotentReceiver.forget(report.id());
            contadores.errorBroker();
            throw new ServiceUnavailableException(e.getMessage());
        }
        return new FieldReportResponse(report.id().toString(), "ACCEPTED", "");
    }

    private void publishGrouped(UUID batchId, Instant receivedAt, List<Datagrama> datagrams)
            throws ServiceUnavailableException {
        Map<String, List<Datagrama>> normalByTrafo = new LinkedHashMap<>();
        Map<String, List<Datagrama>> criticalByTrafo = new LinkedHashMap<>();
        for (Datagrama d : datagrams) {
            if (isCriticalEvent(d.codigoEvento())) {
                criticalByTrafo.computeIfAbsent(d.transformadorId(), k -> new ArrayList<>()).add(d);
            } else {
                normalByTrafo.computeIfAbsent(d.transformadorId(), k -> new ArrayList<>()).add(d);
            }
        }
        List<EventProducer.BatchPublishItem> items = new ArrayList<>(
                criticalByTrafo.size() + normalByTrafo.size());
        for (var entry : criticalByTrafo.entrySet()) {
            items.add(new EventProducer.BatchPublishItem(batchId, entry.getKey(), receivedAt, entry.getValue(), true));
        }
        for (var entry : normalByTrafo.entrySet()) {
            items.add(new EventProducer.BatchPublishItem(batchId, entry.getKey(), receivedAt, entry.getValue(), false));
        }
        try {
            producer.publishBatches(items);
        } catch (KafkaEventProducer.BrokerUnavailableException e) {
            contadores.errorBroker();
            throw new ServiceUnavailableException(e.getMessage());
        }
    }

    private boolean isCriticalEvent(String codigoEvento) {
        return reglas.interpretar(codigoEvento).rutaPrioritaria();
    }

    private static Datagrama toDomain(DatagramDto dto) {
        UUID id = parseUuid(dto.id).orElseThrow(() -> new IllegalArgumentException("id inválido"));
        if (!Double.isFinite(dto.voltageRms) || !Double.isFinite(dto.activePowerKw)
                || !Double.isFinite(dto.accumulatedEnergyKwh)) {
            throw new IllegalArgumentException("valores numéricos no finitos");
        }
        return new Datagrama(
                id,
                dto.meterId,
                dto.transformerId,
                Instant.parse(dto.timestamp),
                BigDecimal.valueOf(dto.voltageRms),
                BigDecimal.valueOf(dto.activePowerKw),
                BigDecimal.valueOf(dto.accumulatedEnergyKwh),
                dto.eventCode,
                Instant.parse(dto.emittedAt)
        );
    }

    private static ReporteCampo toDomainReport(FieldReportDto dto) {
        UUID id = parseUuid(dto.id).orElseThrow(() -> new IllegalArgumentException("id inválido"));
        String meterId = blankToNull(dto.meterId);
        String extRef = blankToNull(dto.externalRef);
        Instant originalDate = blankToNull(dto.originalDate) == null ? null : Instant.parse(dto.originalDate);
        return new ReporteCampo(
                id,
                dto.crewId,
                dto.transformerId,
                meterId,
                dto.fieldEventType,
                Instant.parse(dto.occurredAt),
                Instant.parse(dto.emittedAt),
                extRef,
                originalDate
        );
    }

    private static String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s;
    }

    private static Optional<UUID> parseUuid(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(raw));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
