package co.edu.smartgrid.distribuida.broker;

import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.ReporteCampo;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Eventos publicados en Kafka entre Ingestion y TelemetryProcessing. */
public final class KafkaEvents {

    private KafkaEvents() { }

    /** Lote de datagramas válidos para un mismo transformador (clave de partición = transformadorId). */
    public record TelemetryBatchEvent(
            UUID loteId,
            String transformadorId,
            Instant recibidoEn,
            List<Datagrama> datagramas
    ) { }

    /** Reporte de campo validado (clave de partición = transformadorId). */
    public record FieldReportEvent(
            Instant recibidoEn,
            ReporteCampo reporte
    ) { }
}
