package co.edu.smartgrid.distribuida.broker;

/** Constantes de tópicos y configuración compartida de Apache Kafka. */
public final class KafkaTopics {

    public static final String TELEMETRIA = "telemetria";
    public static final String EVENTOS_CRITICOS = "eventos-criticos";
    public static final String REPORTES_CAMPO = "reportes-campo";

    public static final String PROCESSING_GROUP = "telemetry-processing-group";

    private KafkaTopics() { }
}
