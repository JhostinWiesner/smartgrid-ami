package co.edu.smartgrid.monolito;

import co.edu.smartgrid.comun.usuarios.CargadorUsuarios;
import co.edu.smartgrid.comun.usuarios.OperadorConfig;
import co.edu.smartgrid.monolito.consola.CircuitosDelOperador;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import static co.edu.smartgrid.monolito.ApoyoRecepcion.dg;
import static co.edu.smartgrid.monolito.ApoyoRecepcion.enviar;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Consola R4: el estado se sirve por sesión (cada operador ve solo sus circuitos) desde la caché en memoria, y las 30
 * consolas inician sesión por formulario una vez y reutilizan la cookie de sesión (no HTTP Basic).
 */
@AutoConfigureMockMvc
class ConsolaTest extends PruebaConBd {

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper json;
    @Autowired
    CircuitosDelOperador circuitosCache;

    @BeforeEach
    void limpiar() {
        limpiarOperacion();
    }

    @AfterEach
    void restaurar() {
        restaurarCargaInicial();
        circuitosCache.invalidar();
    }

    private MockHttpSession iniciarSesion(String usuario) throws Exception {
        MockHttpSession sesion = (MockHttpSession) mvc.perform(formLogin("/login").user(usuario).password(usuario + "-dev"))
                .andReturn().getRequest().getSession();
        assertThat(sesion).as("sesión de %s", usuario).isNotNull();
        return sesion;
    }

    private JsonNode estado(MockHttpSession sesion) throws Exception {
        var res = mvc.perform(get("/api/v1/estado").session(sesion).accept(MediaType.APPLICATION_JSON)).andReturn()
                .getResponse();
        assertThat(res.getStatus()).isEqualTo(200);
        return json.readTree(res.getContentAsString());
    }

    private static List<String> ids(JsonNode circuitos) {
        return StreamSupport.stream(circuitos.spliterator(), false).map(c -> c.get("id").asText()).toList();
    }

    private static JsonNode circuito(JsonNode vista, String id) {
        return StreamSupport.stream(vista.get("circuitos").spliterator(), false)
                .filter(c -> c.get("id").asText().equals(id)).findFirst().orElseThrow();
    }

    // ---- por sesión -------------------------------------------------------------------------------------------

    @Test
    void unOperadorRecibeSoloSusCircuitosConSusTransformadores() throws Exception {
        JsonNode vista = estado(iniciarSesion("op01"));       // OP-01 → MT-01
        assertThat(vista.get("alcance").asText()).isEqualTo("OPERADOR");
        assertThat(vista.get("usuario").asText()).isEqualTo("op01");
        assertThat(ids(vista.get("circuitos"))).containsExactly("MT-01");
        JsonNode mt01 = circuito(vista, "MT-01");
        assertThat(mt01.get("transformadores")).hasSize(20);
        JsonNode t101 = mt01.get("transformadores").get(0);
        assertThat(t101.get("id").asText()).isEqualTo("T-101");
        assertThat(t101.get("latitud").asDouble()).isEqualTo(3.461236);
        assertThat(t101.get("longitud").asDouble()).isEqualTo(-76.511479);
        assertThat(t101.get("estado").asText()).isEqualTo("NORMAL");
        assertThat(t101.get("barrio").asText()).isNotBlank();
        assertThat(vista.get("generadoEn").asText()).endsWith("Z");        // UTC (ADR 0005)

        assertThat(ids(estado(iniciarSesion("op10")).get("circuitos"))).containsExactly("MT-02");    // OP-10 → MT-02
        assertThat(ids(estado(iniciarSesion("op30")).get("circuitos"))).containsExactly("MT-04");    // OP-30 → MT-04
    }

    @Test
    void elAdministradorVeTodaLaRedYElParametroOperadorNoExiste() throws Exception {
        MockHttpSession admin = iniciarSesion("admin");
        JsonNode vista = estado(admin);
        assertThat(vista.get("alcance").asText()).isEqualTo("RED");
        assertThat(ids(vista.get("circuitos"))).containsExactly("MT-01", "MT-02", "MT-03", "MT-04");
        long transformadores = StreamSupport.stream(vista.get("circuitos").spliterator(), false)
                .mapToLong(c -> c.get("transformadores").size()).sum();
        assertThat(transformadores).isEqualTo(80);
        // un operador no puede pedir otro operador ni otro circuito por parámetro: se toma de la sesión
        var res = mvc.perform(get("/api/v1/estado").param("operador", "OP-10").session(iniciarSesion("op01")))
                .andReturn().getResponse();
        assertThat(ids(json.readTree(res.getContentAsString()).get("circuitos"))).containsExactly("MT-01");
    }

    @Test
    void sinSesionOConOtroRolNoHayEstado() throws Exception {
        assertThat(mvc.perform(get("/api/v1/estado")).andReturn().getResponse().getStatus()).isEqualTo(401);
        assertThat(mvc.perform(get("/api/v1/estado").session(iniciarSesion("analista"))).andReturn().getResponse()
                .getStatus()).isEqualTo(403);
        assertThat(mvc.perform(get("/consola").session(iniciarSesion("analista"))).andReturn().getResponse().getStatus())
                .isEqualTo(403);
    }

    @Test
    void unOperadorSinAsignacionesVeUnaListaVacia() throws Exception {
        jdbc.update("DELETE FROM catalogo.asignacion WHERE operador_id = 'OP-05'");
        circuitosCache.invalidar();
        JsonNode vista = estado(iniciarSesion("op05"));
        assertThat(vista.get("circuitos")).isEmpty();
    }

    @Test
    void laReasignacionDelAdministradorSeVeEnLaMismaSesion() throws Exception {
        MockHttpSession operador = iniciarSesion("op02");
        assertThat(ids(estado(operador).get("circuitos"))).containsExactly("MT-01");
        mvc.perform(post("/admin/asignaciones").session(iniciarSesion("admin")).with(csrf()).param("operadorId", "OP-02")
                .param("circuitoId", "MT-03"));
        assertThat(ids(estado(operador).get("circuitos"))).containsExactly("MT-01", "MT-03");
    }

    // ---- refleja el estado ------------------------------------------------------------------------------------------

    @Test
    void laVistaRefleja_elCorteConSuInstanteYLaRetencion() throws Exception {
        MockHttpSession operador = iniciarSesion("op01");
        enviar(mvc, json, List.of(dg("SM-0001", "T-101", 30, "LAST_GASP"), dg("SM-0002", "T-101", 30, "TAMPER_ALARM"),
                dg("SM-0009", "T-102", 30, "VOLTAGE_SAG")));
        JsonNode mt01 = circuito(estado(operador), "MT-01");
        assertThat(mt01.get("estado").asText()).isEqualTo("CORTE");
        assertThat(mt01.get("desde").asText()).isEqualTo("2025-01-01T00:00:30Z");
        Map<String, String> porTransformador = new LinkedHashMap<>();
        mt01.get("transformadores").forEach(t -> porTransformador.put(t.get("id").asText(), t.get("estado").asText()));
        assertThat(porTransformador).containsEntry("T-101", "CORTE").containsEntry("T-102", "ADVERTENCIA")
                .containsEntry("T-103", "NORMAL");

        enviar(mvc, json, List.of(dg("SM-0001", "T-101", 60, "NORMAL"), dg("SM-0002", "T-101", 60, "NORMAL"),
                dg("SM-0009", "T-102", 60, "NORMAL")));
        JsonNode despues = circuito(estado(operador), "MT-01");
        assertThat(despues.get("estado").asText()).isEqualTo("SOSPECHA_FRAUDE");      // el CORTE terminó; el fraude persiste
        assertThat(despues.get("transformadores").get(1).get("estado").asText()).isEqualTo("NORMAL");   // T-102
    }

    @Test
    void elPollingNoConsultaLaBase() throws Exception {
        MockHttpSession operador = iniciarSesion("op03");
        estado(operador);                                         // primera consulta: llena la caché de asignaciones
        enviar(mvc, json, List.of(dg("SM-0003", "T-101", 30, "LAST_GASP")));
        // se vacían las tablas: si el polling leyera la base, perdería el estado; la caché en memoria lo conserva
        jdbc.execute("TRUNCATE operacion.estado_actual, operacion.cambio_estado");
        jdbc.update("DELETE FROM catalogo.asignacion");
        for (int i = 0; i < 5; i++) {
            assertThat(circuito(estado(operador), "MT-01").get("estado").asText()).isEqualTo("CORTE");
        }
    }

    // ---- escenario 3: las 30 consolas ---------------------------------------------------------------------------------

    @Test
    void lasTreintaConsolasIniciaSesionUnaVezYSoloVenSuCircuito() throws Exception {
        List<OperadorConfig> operadores = CargadorUsuarios.operadores();
        assertThat(operadores).hasSize(30);
        Map<String, MockHttpSession> sesiones = new LinkedHashMap<>();
        for (OperadorConfig o : operadores) {        // cada consola inicia sesión por formulario una sola vez
            sesiones.put(o.operadorId(), iniciarSesion("op" + o.operadorId().substring(3)));
        }
        // una caída en MT-01 (T-101)
        long inicio = System.nanoTime();
        enviar(mvc, json, List.of(dg("SM-0001", "T-101", 30, "LAST_GASP")));
        List<Long> latenciasMs = new ArrayList<>();
        for (OperadorConfig o : operadores) {
            JsonNode vista = estado(sesiones.get(o.operadorId()));        // reutiliza la cookie de sesión
            latenciasMs.add((System.nanoTime() - inicio) / 1_000_000);
            assertThat(ids(vista.get("circuitos"))).as(o.operadorId()).containsExactly(o.circuitoId());
            String esperado = o.circuitoId().equals("MT-01") ? "CORTE" : "NORMAL";
            assertThat(vista.get("circuitos").get(0).get("estado").asText()).as(o.operadorId()).isEqualTo(esperado);
        }
        // solo los 8 operadores de MT-01 ven la caída; ningún otro operador recibe datos de MT-01
        assertThat(operadores.stream().filter(o -> o.circuitoId().equals("MT-01")).count()).isEqualTo(8);
        List<Long> ordenadas = latenciasMs.stream().sorted().collect(Collectors.toList());
        long p95 = ordenadas.get((int) Math.ceil(0.95 * ordenadas.size()) - 1);
        assertThat(p95).as("datagrama → consola (p95, ms)").isLessThan(2000);
    }

    // ---- página ------------------------------------------------------------------------------------------------------

    @Test
    void laPaginaDeLaConsolaUsaLeafletLocalYPollingDeUnSegundo() throws Exception {
        var res = mvc.perform(get("/consola").session(iniciarSesion("op01")).accept(MediaType.TEXT_HTML)).andReturn()
                .getResponse();
        assertThat(res.getStatus()).isEqualTo(200);
        String html = res.getContentAsString();
        assertThat(html).contains("id=\"mapa\"").contains("/vendor/leaflet/leaflet.js").contains("/js/consola.js")
                .contains("data-polling=\"1000\"").contains("data-api=\"/api/v1/estado\"").contains("Mis circuitos");
        assertThat(html).doesNotContain("unpkg.com").doesNotContain("cdn");     // sin CDN: Leaflet va en static/
        assertThat(html).contains("tile.openstreetmap.org/{z}/{x}/{y}.png");   // teselas configurables
        assertThat(mvc.perform(get("/vendor/leaflet/leaflet.js")).andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(get("/vendor/leaflet/leaflet.css")).andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(get("/js/consola.js")).andReturn().getResponse().getStatus()).isEqualTo(200);
        var admin = mvc.perform(get("/consola").session(iniciarSesion("admin")).accept(MediaType.TEXT_HTML)).andReturn()
                .getResponse().getContentAsString();
        assertThat(admin).contains("Toda la red");
    }
}
