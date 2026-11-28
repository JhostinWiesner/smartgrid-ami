package co.edu.smartgrid.distribuida.processing;

import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.comun.estado.ReglasEstado;
import co.edu.smartgrid.comun.modelo.Dispositivo;
import co.edu.smartgrid.comun.modelo.EstadoOperativo;
import co.edu.smartgrid.comun.topologia.Topologia;
import co.edu.smartgrid.distribuida.broker.KafkaTopics;
import co.edu.smartgrid.distribuida.cod.CodIceClient;
import co.edu.smartgrid.distribuida.cod.CodNetworkState;
import co.edu.smartgrid.distribuida.cod.MonitoringObserverI;
import co.edu.smartgrid.distribuida.cod.SseEmitterManager;
import co.edu.smartgrid.distribuida.ingestion.DatagramBatchValidator;
import co.edu.smartgrid.distribuida.ingestion.IdempotentReceiver;
import co.edu.smartgrid.distribuida.ingestion.IngestionProxy;
import co.edu.smartgrid.distribuida.ingestion.KafkaEventProducer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.test.EmbeddedKafkaKraftBroker;
import org.testcontainers.containers.PostgreSQLContainer;
import smartgrid.telemetry.DatagramBatchDto;
import smartgrid.telemetry.DatagramDto;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tarea 2: dos instancias de TelemetryProcessing (mismo grupo de consumidores, 8 particiones, cada una con su endpoint
 * Ice) y un COD suscrito a las dos. Los cambios de las 4 zonas (circuitos) llegan al COD; al detener una instancia, los
 * cambios siguen llegando por la otra después del rebalanceo.
 */
class DosInstanciasProcessingConCodTest {

    private static final Instant T0 = Instant.parse("2025-01-01T00:00:00Z");
    private static final List<String> CIRCUITOS = List.of("MT-01", "MT-02", "MT-03", "MT-04");

    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16.6");
    static EmbeddedKafkaKraftBroker kafka;
    static ConfigurableApplicationContext instanciaA;
    static ConfigurableApplicationContext instanciaB;

    @BeforeAll
    static void arrancar() {
        POSTGRES.start();
        kafka = new EmbeddedKafkaKraftBroker(1, 8, KafkaTopics.TELEMETRIA, KafkaTopics.EVENTOS_CRITICOS,
                KafkaTopics.REPORTES_CAMPO);
        kafka.afterPropertiesSet();
        instanciaA = arrancarInstancia();
        instanciaB = arrancarInstancia();
    }

    private static ConfigurableApplicationContext arrancarInstancia() {
        return new SpringApplicationBuilder(ProcessingApp.class)
                .web(WebApplicationType.NONE)
                // argumentos de línea de comandos: tienen más precedencia que application.yml
                .run("--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                        "--spring.datasource.username=" + POSTGRES.getUsername(),
                        "--spring.datasource.password=" + POSTGRES.getPassword(),
                        "--spring.kafka.bootstrap-servers=" + kafka.getBrokersAsString(),
                        "--smartgrid.processing.ice-endpoints=tcp -h 127.0.0.1 -p 0",
                        "--smartgrid.data-dir=" + System.getProperty("smartgrid.data-dir"));
    }

    @AfterAll
    static void detener() {
        for (ConfigurableApplicationContext c : new ConfigurableApplicationContext[] {instanciaA, instanciaB}) {
            if (c != null && c.isActive()) {
                c.close();
            }
        }
        if (kafka != null) {
            kafka.destroy();
        }
        POSTGRES.stop();
    }

    private static String proxyDe(ConfigurableApplicationContext c) {
        return "StatePublisher:" + c.getBean(ProcessingIceServer.class).publishedEndpointString();
    }

    /** Particiones que la instancia tiene asignadas en este momento (suma de sus contenedores de escucha). */
    private static int particiones(ConfigurableApplicationContext c) {
        if (!c.isActive()) {
            return 0;
        }
        return c.getBean(KafkaListenerEndpointRegistry.class).getListenerContainers().stream()
                .mapToInt(l -> l.getAssignedPartitions() == null ? 0 : l.getAssignedPartitions().size()).sum();
    }

    private static void esperar(String que, BooleanSupplier condicion) throws InterruptedException {
        long limite = System.currentTimeMillis() + 60_000;
        while (!condicion.getAsBoolean()) {
            if (System.currentTimeMillis() > limite) {
                throw new AssertionError("Tiempo agotado esperando: " + que);
            }
            Thread.sleep(200);
        }
    }

    @Test
    void losCambiosDeLas4ZonasLleganAlCodYSiguenTrasDetenerUnaInstancia() throws Exception {
        Topologia topologia = Topologia.cargar(Path.of(System.getProperty("smartgrid.data-dir")));
        CodNetworkState estado = new CodNetworkState(topologia);
        CodIceClient cod = new CodIceClient(new MonitoringObserverI(estado, new SseEmitterManager(estado)), estado,
                "cod-2inst", "tcp -h 127.0.0.1 -p 0", "", proxyDe(instanciaA) + "," + proxyDe(instanciaB));
        cod.start();
        try (KafkaEventProducer productor = new KafkaEventProducer(kafka.getBrokersAsString())) {
            assertThat(cod.instanciasSuscritas()).isEqualTo(2);
            IngestionProxy ingesta = new IngestionProxy(
                    new DatagramBatchValidator(topologia, CatalogoEventosCampo.porDefecto()), new IdempotentReceiver(),
                    productor, ReglasEstado.porDefecto());

            // las 24 particiones (3 tópicos x 8) están repartidas entre las dos instancias
            esperar("reparto de las 24 particiones entre las dos instancias",
                    () -> particiones(instanciaA) > 0 && particiones(instanciaB) > 0
                            && particiones(instanciaA) + particiones(instanciaB) == 24);

            // Fase 1: un corte en un transformador de cada una de las 4 zonas, con las dos instancias vivas
            List<String> fase1 = List.of("T-101", "T-201", "T-301", "T-401");
            lastGasp(ingesta, topologia, fase1, 30);
            esperar("fase 1: los 4 transformadores en CORTE en el COD",
                    () -> fase1.stream().allMatch(t -> estado.transformador(t).estado() == EstadoOperativo.CORTE));
            for (String circuito : CIRCUITOS) {
                esperar("fase 1: circuito " + circuito + " en CORTE",
                        () -> estado.circuito(circuito).estado() == EstadoOperativo.CORTE);
            }
            // cada cambio llega con el id y el emitidoEn del datagrama que lo causó (E3)
            fase1.forEach(t -> {
                assertThat(estado.transformador(t).causaId()).isNotBlank();
                assertThat(estado.transformador(t).causaEmitidoEn()).isNotNull();
            });

            // Se detiene una instancia: sus particiones pasan a la otra (rebalanceo)
            instanciaA.close();
            esperar("rebalanceo: la instancia viva toma las 24 particiones", () -> particiones(instanciaB) == 24);

            // Fase 2: cortes en otros transformadores de las 4 zonas; deben llegar por la instancia que sigue viva
            List<String> fase2 = List.of("T-102", "T-202", "T-302", "T-402");
            lastGasp(ingesta, topologia, fase2, 90);
            esperar("fase 2: los 4 transformadores en CORTE en el COD tras el rebalanceo",
                    () -> fase2.stream().allMatch(t -> estado.transformador(t).estado() == EstadoOperativo.CORTE));
        } finally {
            cod.stop();
        }
    }

    private static void lastGasp(IngestionProxy ingesta, Topologia topologia, List<String> transformadores, int seg)
            throws Exception {
        for (String t : transformadores) {
            String medidor = topologia.dispositivos().stream()
                    .filter(d -> d.transformadorId().equals(t) && d.id().startsWith("SM-")).map(Dispositivo::id)
                    .findFirst().orElseThrow();
            String ts = T0.plusSeconds(seg).toString();
            ingesta.ingestBatch(new DatagramBatchDto(UUID.randomUUID().toString(), ts, new DatagramDto[] {
                    new DatagramDto(UUID.randomUUID().toString(), medidor, t, ts, 119.0, 0.0, 10.0, "LAST_GASP",
                            Instant.now().toString())}), Instant.now());
        }
    }
}
