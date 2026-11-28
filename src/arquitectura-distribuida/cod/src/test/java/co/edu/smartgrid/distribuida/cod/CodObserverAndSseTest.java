package co.edu.smartgrid.distribuida.cod;

import co.edu.smartgrid.comun.modelo.EstadoOperativo;
import co.edu.smartgrid.distribuida.ice.IceHelper;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.Util;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import smartgrid.observer.ElementState;
import smartgrid.observer.MonitoringObserverPrx;
import smartgrid.observer.StateUpdate;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class CodObserverAndSseTest {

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
        r.add("smartgrid.cod.ice-endpoints", () -> "tcp -h 127.0.0.1 -p 0");
        r.add("smartgrid.cod.state-publisher-proxies", () -> "");
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    CodIceClient iceClient;
    @Autowired
    CodNetworkState networkState;

    @Test
    @WithMockUser(username = "op01", roles = {"OPERADOR"})
    void recibeCallbackIceYFiltraPorCircuitoDelOperadorEnJsonYSse() throws Exception {
        networkState.clear();

        try (Communicator caller = IceHelper.initialize(Map.of())) {
            MonitoringObserverPrx obs = MonitoringObserverPrx.checkedCast(
                    caller.stringToProxy("MonitoringObserver-cod-1:" + iceClient.publishedEndpointString()));

            obs.notifyStateChange(new StateUpdate("T-101", "MT-01", new ElementState[] {
                    new ElementState("TRANSFORMADOR", "T-101", "CORTE", "2025-01-01T00:00:30Z", "", "", ""),
                    new ElementState("CIRCUITO", "MT-01", "CORTE", "2025-01-01T00:00:30Z", "", "", "")
            }));
        }

        assertThat(networkState.transformador("T-101").estado()).isEqualTo(EstadoOperativo.CORTE);
        assertThat(networkState.circuito("MT-01").estado()).isEqualTo(EstadoOperativo.CORTE);

        // op01 tiene asignado MT-01
        mvc.perform(get("/api/v1/estado"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.alcance").value("OPERADOR"))
                .andExpect(jsonPath("$.circuitos[0].id").value("MT-01"))
                .andExpect(jsonPath("$.circuitos[0].estado").value("CORTE"));

        mvc.perform(get("/api/v1/estado/stream"))
                .andExpect(status().isOk())
                .andExpect(request().asyncStarted());
    }

    @Test
    @WithMockUser(username = "op01", roles = {"OPERADOR"})
    void lasMetricasSoloLasVeElAdministrador() throws Exception {
        mvc.perform(get("/actuator/metrics")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin", roles = {"ADMINISTRADOR"})
    void elAdministradorVeLasMetricasDelCod() throws Exception {
        mvc.perform(get("/actuator/metrics/cod.sse.clientes")).andExpect(status().isOk());
    }
}
