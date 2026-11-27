package co.edu.smartgrid.distribuida.ingestion;

import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.ReporteCampo;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Puerto de publicación de eventos hacia el MessageBroker (Kafka). */
public interface EventProducer extends AutoCloseable {

    record BatchPublishItem(UUID loteId, String transformadorId, Instant recibidoEn,
                            List<Datagrama> datagramas, boolean critical) { }

    default void publishBatch(UUID loteId, String transformadorId, Instant recibidoEn,
                              List<Datagrama> datagramas, boolean critical) {
        publishBatches(List.of(new BatchPublishItem(loteId, transformadorId, recibidoEn, datagramas, critical)));
    }

    /** Publica múltiples sub-lotes en paralelo y espera la confirmación del broker para todos. */
    void publishBatches(List<BatchPublishItem> items);

    void publishFieldReport(Instant recibidoEn, ReporteCampo reporte);

    @Override
    default void close() { }
}
