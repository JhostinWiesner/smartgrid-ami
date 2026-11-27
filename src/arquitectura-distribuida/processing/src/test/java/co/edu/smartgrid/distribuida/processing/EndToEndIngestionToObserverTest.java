package co.edu.smartgrid.distribuida.processing;

import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.comun.estado.ReglasEstado;
import co.edu.smartgrid.comun.modelo.EstadoOperativo;
import co.edu.smartgrid.comun.topologia.Topologia;
import co.edu.smartgrid.distribuida.broker.KafkaTopics;
import co.edu.smartgrid.distribuida.ice.IceHelper;
import co.edu.smartgrid.distribuida.ingestion.DatagramBatchValidator;
import co.edu.smartgrid.distribuida.ingestion.IdempotentReceiver;
import co.edu.smartgrid.distribuida.ingestion.IngestionProxy;
import co.edu.smartgrid.distribuida.ingestion.KafkaEventProducer;
import co.edu.smartgrid.distribuida.ingestion.TelemetryIngestorI;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.Current;
import com.zeroc.Ice.ObjectAdapter;
import com.zeroc.Ice.Util;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import smartgrid.observer.MonitoringObserver;
import smartgrid.observer.MonitoringObserverPrx;
import smartgrid.observer.StatePublisherPrx;
import smartgrid.observer.StateUpdate;
import smartgrid.telemetry.BatchResponse;
import smartgrid.telemetry.DatagramBatchDto;
import smartgrid.telemetry.DatagramDto;
import smartgrid.telemetry.TelemetryIngestorPrx;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prueba E2E real: Emisor Ice -> Ingestion (TelemetryIngestorI + KafkaEventProducer con LZ4) -> Kafka ->
 * TelemetryProcessing (Pipeline) -> PostgreSQL 16.6 -> StatePublisher (Ice callback) -> Observer.
 */
@SpringBootTest
@Testcontainers
@EmbeddedKafka(partitions = 4, topics = {
        KafkaTopics.TELEMETRIA,
        KafkaTopics.EVENTOS_CRITICOS,
        KafkaTopics.REPORTES_CAMPO
})
class EndToEndIngestionToObserverTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16.6")
            .withDatabaseName("smartgrid")
            .withUsername("smartgrid")
            .withPassword("smartgrid");

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        r.add("spring.datasource.username", POSTGRES::getUsername);
        r.add("spring.datasource.password", POSTGRES::getPassword);
        r.add("spring.kafka.bootstrap-servers", () -> System.getProperty("spring.embedded.kafka.brokers"));
        r.add("smartgrid.processing.ice-endpoints", () -> "tcp -h 127.0.0.1 -p 0");
        r.add("smartgrid.processing.concurrency", () -> "4");
    }

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    Topologia topologia;
    @Autowired
    ReglasEstado reglas;
    @Autowired
    CatalogoEventosCampo catalogo;
    @Autowired
    NetworkStateCache cache;
    @Autowired
    ProcessingIceServer processingIce;

    @BeforeEach
    void limpiar() {
        jdbc.execute("TRUNCATE operacion.lectura, operacion.evento, operacion.estado_actual, operacion.cambio_estado RESTART IDENTITY");
        cache.reiniciar();
    }

    @Test
    void flujoCompletoAltaConcurrenciaDeIngestionHastaObserver() throws Exception {
        String bootstrap = System.getProperty("spring.embedded.kafka.brokers");
        DatagramBatchValidator validator = new DatagramBatchValidator(topologia, catalogo);

        try (KafkaEventProducer producer = new KafkaEventProducer(bootstrap);
             Communicator ingComm = IceHelper.initialize(Map.of(
                     "IngestionAdapter.Endpoints", "tcp -h 127.0.0.1 -p 0",
                     "Ice.ThreadPool.Server.Size", "8",
                     "Ice.ThreadPool.Server.SizeMax", "16"));
             Communicator obsComm = IceHelper.initialize(Map.of(
                     "ObsAdapter.Endpoints", "tcp -h 127.0.0.1 -p 0"))) {

            IngestionProxy proxy = new IngestionProxy(validator, new IdempotentReceiver(), producer, reglas);
            ObjectAdapter ingAdapter = ingComm.createObjectAdapter("IngestionAdapter");
            var ingObj = ingAdapter.add(new TelemetryIngestorI(proxy), Util.stringToIdentity("TelemetryIngestor"));
            ingAdapter.activate();
            TelemetryIngestorPrx ingestor = TelemetryIngestorPrx.checkedCast(ingObj);

            CountDownLatch corteLatch = new CountDownLatch(1);
            ObjectAdapter obsAdapter = obsComm.createObjectAdapter("ObsAdapter");
            MonitoringObserver obsServant = (StateUpdate update, Current current) -> {
                for (var c : update.changes) {
                    if ("T-101".equals(c.elementId) && "CORTE".equals(c.state)) {
                        corteLatch.countDown();
                    }
                }
            };
            var obsPrx = MonitoringObserverPrx.uncheckedCast(
                    obsAdapter.add(obsServant, Util.stringToIdentity("ObsE2E")));
            obsAdapter.activate();

            StatePublisherPrx pubPrx = StatePublisherPrx.checkedCast(
                    obsComm.stringToProxy("StatePublisher:" + processingIce.publishedEndpointString()));
            pubPrx.subscribe("e2e-obs", obsPrx);

            // Enviar 8 hilos concurrentes x 5 lotes de 100 datagramas (4.000 datagramas) + 1 LAST_GASP
            Instant t0 = Instant.parse("2025-01-01T00:00:00Z");
            int threads = 8;
            int batchesPerThread = 5;
            int perBatch = 100;
            ExecutorService pool = Executors.newFixedThreadPool(threads);
            List<Future<BatchResponse>> futures = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                final int threadIdx = t;
                futures.add(pool.submit(() -> {
                    BatchResponse last = null;
                    for (int b = 0; b < batchesPerThread; b++) {
                        DatagramDto[] arr = new DatagramDto[perBatch];
                        for (int i = 0; i < perBatch; i++) {
                            String meter = "SYN-T-101-" + String.format("%04d", (threadIdx * 100 + i) + 1);
                            String ts = t0.plusSeconds(b + 1L).toString();
                            arr[i] = new DatagramDto(UUID.randomUUID().toString(), meter, "T-101",
                                    ts, 120.0, 0.5, 10.0, "NORMAL", ts);
                        }
                        last = ingestor.submitDatagramBatch(
                                new DatagramBatchDto(UUID.randomUUID().toString(), t0.toString(), arr));
                    }
                    return last;
                }));
            }
            for (Future<BatchResponse> f : futures) {
                BatchResponse r = f.get(30, TimeUnit.SECONDS);
                assertThat(r.results).hasSize(perBatch);
                assertThat(r.results).allMatch(res -> "ACCEPTED".equals(res.status));
            }
            pool.shutdown();

            // Enviar LAST_GASP para T-101 y verificar propagación hasta Observer
            String lgTs = t0.plusSeconds(120).toString();
            ingestor.submitDatagramBatch(new DatagramBatchDto(UUID.randomUUID().toString(), lgTs, new DatagramDto[] {
                    new DatagramDto(UUID.randomUUID().toString(), "SM-0001", "T-101", lgTs,
                            119.0, 0.0, 10.0, "LAST_GASP", lgTs)
            }));

            assertThat(corteLatch.await(20, TimeUnit.SECONDS)).isTrue();
            long deadline = System.currentTimeMillis() + 20_000;
            int expectedTotal = threads * batchesPerThread * perBatch + 1;
            while (countLecturas() < expectedTotal && System.currentTimeMillis() < deadline) {
                Thread.sleep(100);
            }
            assertThat(countLecturas()).isEqualTo(expectedTotal);
            assertThat(cache.transformador("T-101").estado()).isEqualTo(EstadoOperativo.CORTE);

            pubPrx.unsubscribe("e2e-obs");
        }
    }

    private int countLecturas() {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM operacion.lectura", Integer.class);
        return n == null ? 0 : n;
    }
}
