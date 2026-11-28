package co.edu.smartgrid.distribuida.processing;

import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.distribuida.broker.KafkaEvents.TelemetryBatchEvent;
import co.edu.smartgrid.distribuida.broker.KafkaTopics;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Las métricas de procesamiento (persistido_en − emitido_en) se calculan igual en los dos backends: el distribuido llena
 * {@code persistido_en} como el monolito, con el valor por defecto de la base ({@code clock_timestamp()}), que es la hora
 * real de la fila al insertarse, y no la del inicio de la transacción ni la del emisor.
 */
@SpringBootTest
@Testcontainers
@EmbeddedKafka(partitions = 1, topics = {KafkaTopics.TELEMETRIA, KafkaTopics.EVENTOS_CRITICOS, KafkaTopics.REPORTES_CAMPO})
class PersistidoEnTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16.6")
            .withDatabaseName("smartgrid").withUsername("smartgrid").withPassword("smartgrid");

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        r.add("spring.datasource.username", POSTGRES::getUsername);
        r.add("spring.datasource.password", POSTGRES::getPassword);
        r.add("spring.kafka.bootstrap-servers", () -> System.getProperty("spring.embedded.kafka.brokers"));
        r.add("smartgrid.processing.ice-endpoints", () -> "tcp -h 127.0.0.1 -p 0");
    }

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    Pipeline pipeline;
    @Autowired
    NetworkStateCache cache;

    @BeforeEach
    void limpiar() {
        jdbc.execute("TRUNCATE operacion.lectura, operacion.evento, operacion.estado_actual, operacion.cambio_estado RESTART IDENTITY");
        cache.reiniciar();
    }

    @Test
    void cadaLecturaTienePersistidoEnPosteriorAlRecibidoEnYAlEmitidoEn() throws Exception {
        Instant emitido = Instant.now().minusMillis(300);
        List<Datagrama> lote = List.of(
                new Datagrama(UUID.randomUUID(), "SM-0001", "T-101", Instant.parse("2025-01-01T00:00:00Z"),
                        new BigDecimal("120.0"), new BigDecimal("0.5"), BigDecimal.TEN, "NORMAL", emitido),
                new Datagrama(UUID.randomUUID(), "SM-0002", "T-101", Instant.parse("2025-01-01T00:00:00Z"),
                        new BigDecimal("120.0"), new BigDecimal("0.5"), BigDecimal.TEN, "NORMAL", emitido));
        Instant antes = Instant.now();
        pipeline.processTelemetryBatch(new TelemetryBatchEvent(UUID.randomUUID(), "T-101", antes.minusMillis(100), lote));
        Instant despues = Instant.now();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM operacion.lectura", Long.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(persistido_en) FROM operacion.lectura", Long.class)).isEqualTo(2);
        // persistido_en es la hora real de la inserción: entre el inicio y el fin de la llamada, y después de emitido_en
        // (la base de la prueba corre en este mismo equipo; con varias máquinas depende del reloj, ver el chequeo de la sala)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM operacion.lectura WHERE persistido_en >= emitido_en "
                + "AND persistido_en >= recibido_en", Long.class)).isEqualTo(2);
        Instant persistido = jdbc.queryForObject("SELECT min(persistido_en) FROM operacion.lectura", java.sql.Timestamp.class)
                .toInstant();
        assertThat(persistido).isBetween(antes.minusSeconds(1), despues.plusSeconds(1));
    }
}
