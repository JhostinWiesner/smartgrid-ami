package co.edu.smartgrid.distribuida.cod;

import co.edu.smartgrid.distribuida.cod.r7.ResultadosR7;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import smartgrid.analytics.AnalysisInProgressException;
import smartgrid.analytics.CircuitBalanceRow;
import smartgrid.analytics.CriticalRow;
import smartgrid.analytics.ExecutionNotFoundException;
import smartgrid.analytics.ExecutionState;
import smartgrid.analytics.TransformerBalanceRow;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** R7 en la COD (ADR 0014): mismo JSON que el monolito, permisos por rol y errores del nodo de analítica. */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class AnalisisR7Test {

    private static final String ID = "11111111-1111-1111-1111-111111111111";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16.6")
            .withDatabaseName("smartgrid").withUsername("smartgrid").withPassword("smartgrid");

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
    @MockitoBean
    ResultadosR7 resultados;

    private static ExecutionState ejecucion(String estado) {
        boolean fin = !estado.equals("EN_CURSO");
        return new ExecutionState(ID, "DISTRIBUIDO", 2, estado, "2026-11-28T10:00:00Z",
                fin ? "2026-11-28T10:00:30Z" : "", fin ? 1000L : -1L, "");
    }

    @Test
    @WithMockUser(username = "analista", roles = {"ANALISTA_PERDIDAS"})
    void lanzaElAnalisisYResponde202() throws Exception {
        when(resultados.iniciar()).thenReturn(ID);
        mvc.perform(post("/api/v1/analisis").with(csrf()))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.ejecucionId").value(ID))
                .andExpect(jsonPath("$.estado").value("EN_CURSO"));
    }

    @Test
    @WithMockUser(username = "analista", roles = {"ANALISTA_PERDIDAS"})
    void unaSegundaEjecucionSimultaneaDa409() throws Exception {
        when(resultados.iniciar()).thenThrow(new AnalysisInProgressException("Ya hay un análisis en curso: " + ID));
        mvc.perform(post("/api/v1/analisis").with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Ya hay un análisis en curso: " + ID));
    }

    @Test
    @WithMockUser(username = "analista", roles = {"ANALISTA_PERDIDAS"})
    void elEstadoTieneElMismoFormatoQueElDelMonolito() throws Exception {
        when(resultados.ejecucion(ID)).thenReturn(ejecucion("COMPLETADA"));
        mvc.perform(get("/api/v1/analisis/" + ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ejecucionId").value(ID))
                .andExpect(jsonPath("$.implementacion").value("DISTRIBUIDO"))
                .andExpect(jsonPath("$.trabajadores").value(2))
                .andExpect(jsonPath("$.estado").value("COMPLETADA"))
                .andExpect(jsonPath("$.inicio").value("2026-11-28T10:00:00Z"))
                .andExpect(jsonPath("$.fin").value("2026-11-28T10:00:30Z"))
                .andExpect(jsonPath("$.duracionSegundos").value(30.0))
                .andExpect(jsonPath("$.lecturas").value(1000))
                .andExpect(jsonPath("$.error").doesNotExist());
    }

    @Test
    @WithMockUser(username = "analista", roles = {"ANALISTA_PERDIDAS"})
    void unaEjecucionEnCursoNoTieneFinNiLecturas() throws Exception {
        when(resultados.ejecucion(ID)).thenReturn(ejecucion("EN_CURSO"));
        mvc.perform(get("/api/v1/analisis/" + ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fin").doesNotExist())
                .andExpect(jsonPath("$.duracionSegundos").doesNotExist())
                .andExpect(jsonPath("$.lecturas").doesNotExist());
    }

    @Test
    @WithMockUser(username = "analista", roles = {"ANALISTA_PERDIDAS"})
    void elBalanceDeTransformadorLlevaLosMontosComoNumerosYLosNulosComoNull() throws Exception {
        when(resultados.balanceTransformadores(eq(ID), any(), any(), any())).thenReturn(List.of(
                new TransformerBalanceRow("T-101", "MT-01", "2025-01", "30582.36", "29516.11", "1066.25", "3.49",
                        "NORMAL (Pérdidas técnicas operativas)", "COMPLETO"),
                new TransformerBalanceRow("T-102", "MT-01", "2025-01", "0.00", "0.00", "", "", "", "SIN_DATOS_MACROMEDIDOR")));
        mvc.perform(get("/api/v1/analisis/" + ID + "/balance").param("mes", "2025-01"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nivel").value("transformador"))
                .andExpect(jsonPath("$.filas[0].transformador_id").value("T-101"))
                .andExpect(jsonPath("$.filas[0].energia_inyectada_kwh").value(30582.36))
                .andExpect(jsonPath("$.filas[0].porcentaje_perdidas").value(3.49))
                .andExpect(jsonPath("$.filas[0].calidad").value("COMPLETO"))
                .andExpect(jsonPath("$.filas[1].perdidas_kwh").value((Object) null))
                .andExpect(jsonPath("$.filas[1].clasificacion").value((Object) null));
    }

    @Test
    @WithMockUser(username = "analista", roles = {"ANALISTA_PERDIDAS"})
    void elBalanceDeCircuitoYLosCriticosSeExponen() throws Exception {
        when(resultados.balanceCircuitos(eq(ID), any(), any())).thenReturn(List.of(
                new CircuitBalanceRow("MT-01", "2025-01", "100.00", "95.00", "5.00", "5.00")));
        when(resultados.criticos(ID)).thenReturn(List.of(new CriticalRow("TRANSFORMADOR", "T-102", "2025-03", 4)));
        mvc.perform(get("/api/v1/analisis/" + ID + "/balance").param("nivel", "circuito"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.filas[0].circuito_id").value("MT-01"))
                .andExpect(jsonPath("$.filas[0].perdidas_kwh").value(5.0));
        mvc.perform(get("/api/v1/analisis/" + ID + "/criticos"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.criticos[0].tipo_elemento").value("TRANSFORMADOR"))
                .andExpect(jsonPath("$.criticos[0].elemento_id").value("T-102"))
                .andExpect(jsonPath("$.criticos[0].primer_mes").value("2025-03"))
                .andExpect(jsonPath("$.criticos[0].meses_alto_riesgo").value(4));
    }

    @Test
    @WithMockUser(username = "analista", roles = {"ANALISTA_PERDIDAS"})
    void unaEjecucionInexistenteDa404() throws Exception {
        when(resultados.ejecucion("nada")).thenThrow(new ExecutionNotFoundException("Ejecución inexistente: nada"));
        mvc.perform(get("/api/v1/analisis/nada")).andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(username = "analista", roles = {"ANALISTA_PERDIDAS"})
    void siElNodoDeAnaliticaNoRespondeDa503() throws Exception {
        when(resultados.ejecuciones()).thenThrow(new ResultadosR7.NoDisponible("no responde", null));
        mvc.perform(get("/api/v1/analisis")).andExpect(status().isServiceUnavailable());
        mvc.perform(get("/consola/r7")).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("no responde")));
    }

    @Test
    @WithMockUser(username = "admin", roles = {"ADMINISTRADOR"})
    void elAdministradorTambienPuedeVerR7() throws Exception {
        when(resultados.ejecuciones()).thenReturn(List.of(ejecucion("COMPLETADA")));
        mvc.perform(get("/consola/r7")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/analisis")).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = "op01", roles = {"OPERADOR"})
    void unOperadorNoPuedeVerNiLanzarR7() throws Exception {
        mvc.perform(get("/consola/r7")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/analisis")).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/analisis").with(csrf())).andExpect(status().isForbidden());
    }
}
