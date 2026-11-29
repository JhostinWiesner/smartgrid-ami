package co.edu.smartgrid.distribuida.operativestorage;

import co.edu.smartgrid.distribuida.ice.IceHelper;
import com.zeroc.Ice.Communicator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import smartgrid.persistence.ElementStateRecord;
import smartgrid.persistence.EventRecord;
import smartgrid.persistence.PersistenceServicePrx;
import smartgrid.persistence.ReadingRecord;
import smartgrid.persistence.StateChangeRecord;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Testcontainers
class OperativeStorageIceTest {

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
        r.add("smartgrid.operative-storage.ice-endpoints", () -> "tcp -h 127.0.0.1 -p 0");
        r.add("smartgrid.operative-storage.ice-pool-size", () -> "4");
        r.add("smartgrid.operative-storage.ice-pool-size-max", () -> "12");
    }

    @Autowired
    OperativeStorageIceServer iceServer;
    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void limpiar() {
        jdbc.execute("TRUNCATE operacion.lectura, operacion.evento, operacion.estado_actual, operacion.cambio_estado RESTART IDENTITY");
    }

    @Test
    void persisteLecturasEventosYEstadosViaIceDeFormaIdempotente() {
        try (Communicator comm = IceHelper.initialize(Map.of())) {
            PersistenceServicePrx proxy = PersistenceServicePrx.checkedCast(
                    comm.stringToProxy("PersistenceService:" + iceServer.publishedEndpointString()));

            String batchId = UUID.randomUUID().toString();
            String dgId = UUID.randomUUID().toString();
            String ts = Instant.parse("2025-01-01T00:00:30Z").toString();

            ReadingRecord[] readings = new ReadingRecord[] {
                    new ReadingRecord(dgId, "SM-0001", "T-101", ts, 120.0, 0.5, 10.0, "LAST_GASP", ts)
            };

            String[] inserted1 = proxy.insertNewReadings(batchId, Instant.now().toString(), readings);
            String[] inserted2 = proxy.insertNewReadings(batchId, Instant.now().toString(), readings);
            assertThat(inserted1).containsExactly(dgId);
            assertThat(inserted2).isEmpty();

            proxy.insertEvents(new EventRecord[] {
                    new EventRecord(dgId, "DATAGRAMA", "SM-0001", "T-101", "LAST_GASP", false,
                            "TECNICO", "Crítica", "CORTE", "", "", ts)
            });
            proxy.saveStates(new ElementStateRecord[] {
                    new ElementStateRecord("DISPOSITIVO", "SM-0001", "CORTE", "NORMAL", ts)
            });
            proxy.recordStateChanges(new StateChangeRecord[] {
                    new StateChangeRecord("DISPOSITIVO", "SM-0001", "NORMAL", "CORTE", dgId, ts)
            });

            ElementStateRecord[] loaded = proxy.loadAllStates();
            assertThat(loaded).hasSize(1);
            assertThat(loaded[0].elementId).isEqualTo("SM-0001");
            assertThat(loaded[0].state).isEqualTo("CORTE");
        }
    }

    @Test
    void elThreadPoolDelServidorIceSeConfiguraPorPropiedad() {
        // Sin esto Ice usa un solo hilo (Server.Size=1) y serializa todas las llamadas de todos los Processing
        assertThat(iceServer.communicator().getProperties().getProperty("Ice.ThreadPool.Server.Size")).isEqualTo("4");
        assertThat(iceServer.communicator().getProperties().getProperty("Ice.ThreadPool.Server.SizeMax")).isEqualTo("12");
    }

    @Test
    void variasLlamadasConcurrentesPersistenCadaLoteUnaVez() throws Exception {
        int llamadas = 16;
        String ts = Instant.parse("2025-01-01T00:00:30Z").toString();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try (Communicator comm = IceHelper.initialize(Map.of())) {
            PersistenceServicePrx proxy = PersistenceServicePrx.checkedCast(
                    comm.stringToProxy("PersistenceService:" + iceServer.publishedEndpointString()));
            List<Callable<Integer>> tareas = new ArrayList<>();
            for (int i = 0; i < llamadas; i++) {
                final int n = i;
                tareas.add(() -> {
                    ReadingRecord[] lecturas = new ReadingRecord[50];
                    for (int j = 0; j < lecturas.length; j++) {
                        lecturas[j] = new ReadingRecord(UUID.randomUUID().toString(), "SM-" + n + "-" + j, "T-101", ts,
                                120.0, 0.5, 10.0, "NORMAL", ts);
                    }
                    return proxy.insertNewReadings(UUID.randomUUID().toString(), Instant.now().toString(), lecturas).length;
                });
            }
            int insertadas = 0;
            for (Future<Integer> f : pool.invokeAll(tareas)) {
                insertadas += f.get();
            }
            assertThat(insertadas).isEqualTo(llamadas * 50);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM operacion.lectura", Integer.class)).isEqualTo(llamadas * 50);
        } finally {
            pool.shutdownNow();
        }
    }
}
