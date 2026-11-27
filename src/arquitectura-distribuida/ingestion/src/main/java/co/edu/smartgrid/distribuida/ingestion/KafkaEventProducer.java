package co.edu.smartgrid.distribuida.ingestion;

import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.distribuida.broker.KafkaEvents.FieldReportEvent;
import co.edu.smartgrid.distribuida.broker.KafkaEvents.TelemetryBatchEvent;
import co.edu.smartgrid.distribuida.broker.KafkaTopics;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.serialization.StringSerializer;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;

/**
 * Productor Kafka de alto throughput e idempotente ({@code acks=all}, {@code enable.idempotence=true},
 * compresión {@code lz4}, {@code linger.ms=5}, {@code batch.size=64KB}) con clave de partición {@code transformadorId}.
 */
public class KafkaEventProducer implements EventProducer {

    private final KafkaProducer<String, String> producer;
    private final ObjectMapper mapper;

    public KafkaEventProducer(String bootstrapServers) {
        Properties props = new Properties();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ProducerConfig.ACKS_CONFIG, "all");
        props.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, "true");
        props.put(ProducerConfig.RETRIES_CONFIG, 5);
        props.put(ProducerConfig.MAX_IN_FLIGHT_REQUESTS_PER_CONNECTION, 5);
        props.put(ProducerConfig.COMPRESSION_TYPE_CONFIG, "lz4");
        props.put(ProducerConfig.LINGER_MS_CONFIG, 5);
        props.put(ProducerConfig.BATCH_SIZE_CONFIG, 65_536);
        props.put(ProducerConfig.BUFFER_MEMORY_CONFIG, 67_108_864L);
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        this.producer = new KafkaProducer<>(props);
        this.mapper = createMapper();
    }

    KafkaEventProducer(KafkaProducer<String, String> producer) {
        this.producer = producer;
        this.mapper = createMapper();
    }

    private static ObjectMapper createMapper() {
        ObjectMapper m = new ObjectMapper();
        m.registerModule(new JavaTimeModule());
        m.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        return m;
    }

    @Override
    public void publishBatches(List<BatchPublishItem> items) {
        if (items == null || items.isEmpty()) {
            return;
        }
        List<Future<RecordMetadata>> futures = new ArrayList<>(items.size());
        for (BatchPublishItem item : items) {
            String topic = item.critical() ? KafkaTopics.EVENTOS_CRITICOS : KafkaTopics.TELEMETRIA;
            TelemetryBatchEvent event = new TelemetryBatchEvent(
                    item.loteId(), item.transformadorId(), item.recibidoEn(), item.datagramas());
            futures.add(producer.send(new ProducerRecord<>(topic, item.transformadorId(), serialize(event))));
        }
        awaitAll(futures, "telemetria/eventos-criticos");
    }

    @Override
    public void publishFieldReport(Instant recibidoEn, ReporteCampo reporte) {
        FieldReportEvent event = new FieldReportEvent(recibidoEn, reporte);
        Future<RecordMetadata> f = producer.send(
                new ProducerRecord<>(KafkaTopics.REPORTES_CAMPO, reporte.transformadorId(), serialize(event)));
        awaitAll(List.of(f), KafkaTopics.REPORTES_CAMPO);
    }

    private String serialize(Object payload) {
        try {
            return mapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Error serializando evento Kafka", e);
        }
    }

    private static void awaitAll(List<Future<RecordMetadata>> futures, String context) {
        try {
            for (Future<RecordMetadata> f : futures) {
                f.get();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrumpido publicando en Kafka", e);
        } catch (ExecutionException e) {
            throw new BrokerUnavailableException("Kafka no disponible al publicar en " + context, e.getCause());
        }
    }

    @Override
    public void close() {
        producer.close();
    }

    public static class BrokerUnavailableException extends RuntimeException {
        public BrokerUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
