package co.edu.smartgrid.distribuida.ingestion;

import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.comun.estado.ReglasEstado;
import co.edu.smartgrid.comun.topologia.Topologia;
import co.edu.smartgrid.distribuida.ice.IceHelper;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.ObjectAdapter;
import com.zeroc.Ice.Util;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.Map;

/**
 * Punto de entrada del nodo Ingestion (JVM-17 puro con ZeroC Ice + Kafka Producer, sin Spring Boot).
 */
public class IngestionApp {

    private static final Logger LOG = LoggerFactory.getLogger(IngestionApp.class);

    public static void main(String[] args) {
        String dataDir = envOrProp("SMARTGRID_DATA_DIR", "smartgrid.data-dir", "data");
        String kafkaBootstrap = envOrProp("SMARTGRID_KAFKA_BOOTSTRAP", "smartgrid.kafka.bootstrap", "localhost:9092");
        String iceEndpoints = envOrProp("SMARTGRID_INGESTION_ENDPOINTS", "smartgrid.ingestion.endpoints",
                "tcp -h 0.0.0.0 -p 10000");

        Topologia topologia = Topologia.cargar(Path.of(dataDir));
        CatalogoEventosCampo catalogo = CatalogoEventosCampo.porDefecto();
        ReglasEstado reglas = ReglasEstado.porDefecto();

        DatagramBatchValidator validator = new DatagramBatchValidator(topologia, catalogo);
        IdempotentReceiver idempotent = new IdempotentReceiver();

        try (EventProducer producer = new KafkaEventProducer(kafkaBootstrap);
             Communicator communicator = IceHelper.initialize(Map.of(
                     "IngestionAdapter.Endpoints", iceEndpoints,
                     "Ice.ThreadPool.Server.Size", "8",
                     "Ice.ThreadPool.Server.SizeMax", "32"
             ))) {
            IceHelper.registerShutdownHook(communicator);
            IngestionProxy proxy = new IngestionProxy(validator, idempotent, producer, reglas);
            ObjectAdapter adapter = communicator.createObjectAdapter("IngestionAdapter");
            adapter.add(new TelemetryIngestorI(proxy), Util.stringToIdentity("TelemetryIngestor"));
            adapter.activate();
            LOG.info("Nodo Ingestion iniciado en [{}] -> Kafka [{}]", iceEndpoints, kafkaBootstrap);
            communicator.waitForShutdown();
        }
    }

    private static String envOrProp(String env, String prop, String def) {
        String v = System.getProperty(prop);
        if (v != null && !v.isBlank()) {
            return v;
        }
        v = System.getenv(env);
        return (v != null && !v.isBlank()) ? v : def;
    }
}
