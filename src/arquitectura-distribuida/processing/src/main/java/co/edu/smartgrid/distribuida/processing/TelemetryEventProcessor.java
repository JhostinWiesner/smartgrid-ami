package co.edu.smartgrid.distribuida.processing;

import co.edu.smartgrid.distribuida.broker.KafkaEvents.FieldReportEvent;
import co.edu.smartgrid.distribuida.broker.KafkaEvents.TelemetryBatchEvent;
import co.edu.smartgrid.distribuida.broker.KafkaTopics;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * TelemetryEventProcessor: consumidor Kafka de los tópicos {@code eventos-criticos}, {@code telemetria} y
 * {@code reportes-campo}. Confirma el offset manualmente solo después de que el {@link Pipeline} persiste.
 */
@Component
public class TelemetryEventProcessor {

    private static final Logger LOG = LoggerFactory.getLogger(TelemetryEventProcessor.class);

    private final ObjectMapper mapper;
    private final Pipeline pipeline;

    public TelemetryEventProcessor(ObjectMapper mapper, Pipeline pipeline) {
        this.mapper = mapper;
        this.pipeline = pipeline;
    }

    @KafkaListener(topics = {KafkaTopics.EVENTOS_CRITICOS, KafkaTopics.TELEMETRIA},
            groupId = KafkaTopics.PROCESSING_GROUP)
    public void onTelemetryBatch(ConsumerRecord<String, String> record, Acknowledgment ack) throws Exception {
        TelemetryBatchEvent event = mapper.readValue(record.value(), TelemetryBatchEvent.class);
        pipeline.processTelemetryBatch(event);
        ack.acknowledge();
    }

    @KafkaListener(topics = KafkaTopics.REPORTES_CAMPO, groupId = KafkaTopics.PROCESSING_GROUP)
    public void onFieldReport(ConsumerRecord<String, String> record, Acknowledgment ack) throws Exception {
        FieldReportEvent event = mapper.readValue(record.value(), FieldReportEvent.class);
        pipeline.processFieldReport(event);
        ack.acknowledge();
        LOG.debug("Reporte procesado desde Kafka: {}", event.reporte().id());
    }
}
