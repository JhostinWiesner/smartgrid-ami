package co.edu.smartgrid.distribuida.processing;

import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.EstadoOperativo;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.distribuida.broker.KafkaEvents.FieldReportEvent;
import co.edu.smartgrid.distribuida.broker.KafkaEvents.TelemetryBatchEvent;
import co.edu.smartgrid.distribuida.broker.KafkaTopics;
import co.edu.smartgrid.distribuida.ice.IceHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.Current;
import com.zeroc.Ice.ObjectAdapter;
import com.zeroc.Ice.Util;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Testcontainers
@EmbeddedKafka(partitions = 1, topics = {
        KafkaTopics.TELEMETRIA,
        KafkaTopics.EVENTOS_CRITICOS,
        KafkaTopics.REPORTES_CAMPO
})
class PipelineAndPersistenceTest {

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
        r.add("smartgrid.processing.concurrency", () -> "1");
    }

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    KafkaTemplate<String, String> kafka;
    @Autowired
    ObjectMapper mapper;
    @Autowired
    NetworkStateCache cache;
    @Autowired
    ProcessingIceServer iceServer;

    private static final Instant T0 = Instant.parse("2025-01-01T00:00:00Z");

    @BeforeEach
    void limpiar() {
        jdbc.execute("TRUNCATE operacion.lectura, operacion.evento, operacion.estado_actual, operacion.cambio_estado RESTART IDENTITY");
        cache.reiniciar();
    }

    @Test
    void consumeDeKafkaPersisteIdempotenteYNotificaObserverPorIce() throws Exception {
        try (Communicator clientComm = IceHelper.initialize(Map.of("ObserverAdapter.Endpoints", "tcp -h 127.0.0.1 -p 0"))) {
            ObjectAdapter obsAdapter = clientComm.createObjectAdapter("ObserverAdapter");
            List<StateUpdate> received = new CopyOnWriteArrayList<>();
            CountDownLatch corteLatch = new CountDownLatch(1);
            CountDownLatch normalLatch = new CountDownLatch(1);

            MonitoringObserver obsServant = (StateUpdate update, Current current) -> {
                received.add(update);
                if (update.changes.length > 0 && "CORTE".equals(update.changes[0].state)) {
                    corteLatch.countDown();
                } else if (update.changes.length > 0 && "NORMAL".equals(update.changes[0].state)) {
                    normalLatch.countDown();
                }
            };
            var obsPrx = MonitoringObserverPrx.uncheckedCast(
                    obsAdapter.add(obsServant, Util.stringToIdentity("Obs1")));
            obsAdapter.activate();

            StatePublisherPrx pubPrx = StatePublisherPrx.checkedCast(
                    clientComm.stringToProxy("StatePublisher:" + iceServer.publishedEndpointString()));
            pubPrx.subscribe("obs-1", obsPrx);

            // 1. Enviar LAST_GASP por eventos-criticos
            UUID lote1 = UUID.randomUUID();
            Datagrama lastGasp = new Datagrama(UUID.randomUUID(), "SM-0001", "T-101", T0.plusSeconds(30),
                    new BigDecimal("119.5"), new BigDecimal("0.5"), new BigDecimal("10.0"), "LAST_GASP", T0.plusSeconds(30));
            kafka.send(KafkaTopics.EVENTOS_CRITICOS, "T-101",
                    mapper.writeValueAsString(new TelemetryBatchEvent(lote1, "T-101", Instant.now(), List.of(lastGasp)))).get();

            assertThat(corteLatch.await(15, TimeUnit.SECONDS)).isTrue();
            assertThat(cache.transformador("T-101").estado()).isEqualTo(EstadoOperativo.CORTE);
            assertThat(cache.circuito("MT-01").estado()).isEqualTo(EstadoOperativo.CORTE);
            assertThat(count("operacion.lectura")).isEqualTo(1);
            assertThat(count("operacion.evento")).isEqualTo(1);

            // 2. Reentrega del mismo lote -> idempotente (no duplica lecturas ni cambios)
            kafka.send(KafkaTopics.EVENTOS_CRITICOS, "T-101",
                    mapper.writeValueAsString(new TelemetryBatchEvent(lote1, "T-101", Instant.now(), List.of(lastGasp)))).get();
            Thread.sleep(500);
            assertThat(count("operacion.lectura")).isEqualTo(1);
            assertThat(count("operacion.cambio_estado")).isEqualTo(3);

            // 3. Restablecimiento con NORMAL por telemetria
            Datagrama normal = new Datagrama(UUID.randomUUID(), "SM-0001", "T-101", T0.plusSeconds(60),
                    new BigDecimal("120.0"), new BigDecimal("0.5"), new BigDecimal("10.1"), "NORMAL", T0.plusSeconds(60));
            kafka.send(KafkaTopics.TELEMETRIA, "T-101",
                    mapper.writeValueAsString(new TelemetryBatchEvent(UUID.randomUUID(), "T-101", Instant.now(), List.of(normal)))).get();

            assertThat(normalLatch.await(15, TimeUnit.SECONDS)).isTrue();
            assertThat(cache.transformador("T-101").estado()).isEqualTo(EstadoOperativo.NORMAL);
            assertThat(cache.circuito("MT-01").estado()).isEqualTo(EstadoOperativo.NORMAL);

            // 4. Reporte de campo por reportes-campo
            ReporteCampo reporte = new ReporteCampo(UUID.randomUUID(), "CUAD-03", "T-102", "SM-0010",
                    "DERIVACION_CLANDESTINA_BYPASS", T0.plusSeconds(90), T0.plusSeconds(91), null, null);
            kafka.send(KafkaTopics.REPORTES_CAMPO, "T-102",
                    mapper.writeValueAsString(new FieldReportEvent(Instant.now(), reporte))).get();

            long deadline = System.currentTimeMillis() + 10_000;
            while (cache.transformador("T-102").estado() != EstadoOperativo.SOSPECHA_FRAUDE
                    && System.currentTimeMillis() < deadline) {
                Thread.sleep(100);
            }
            assertThat(cache.transformador("T-102").estado()).isEqualTo(EstadoOperativo.SOSPECHA_FRAUDE);
            assertThat(received).isNotEmpty();

            pubPrx.unsubscribe("obs-1");
        }
    }

    private int count(String table) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
        return n == null ? 0 : n;
    }
}
