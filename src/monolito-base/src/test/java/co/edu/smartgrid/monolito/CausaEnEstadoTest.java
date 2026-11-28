package co.edu.smartgrid.monolito;

import co.edu.smartgrid.comun.modelo.Datagrama;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.stream.StreamSupport;

import static co.edu.smartgrid.monolito.ApoyoRecepcion.dg;
import static co.edu.smartgrid.monolito.ApoyoRecepcion.enviar;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * E3: cada cambio de estado que llega a la consola lleva el id y el {@code emitidoEn} del datagrama que lo causó, para
 * medir la latencia de notificación (emisión → recepción).
 */
@AutoConfigureMockMvc
class CausaEnEstadoTest extends PruebaConBd {

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper json;

    @BeforeEach
    void limpiar() {
        limpiarOperacion();
    }

    private JsonNode transformador(String id) throws Exception {
        MockHttpSession sesion = (MockHttpSession) mvc.perform(formLogin("/login").user("op01").password("op01-dev"))
                .andReturn().getRequest().getSession();
        var res = mvc.perform(get("/api/v1/estado").session(sesion).accept(MediaType.APPLICATION_JSON)).andReturn()
                .getResponse();
        JsonNode vista = json.readTree(res.getContentAsString());
        return StreamSupport.stream(vista.get("circuitos").spliterator(), false)
                .flatMap(c -> StreamSupport.stream(c.get("transformadores").spliterator(), false))
                .filter(t -> t.get("id").asText().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void elCambioDeEstadoTraeElIdYElEmitidoEnDelDatagramaQueLoCauso() throws Exception {
        Datagrama normal = dg("SM-0001", "T-101", 0);
        Datagrama lastGasp = dg("SM-0001", "T-101", 30, "LAST_GASP");
        enviar(mvc, json, java.util.List.of(normal));
        enviar(mvc, json, java.util.List.of(lastGasp));

        JsonNode t101 = transformador("T-101");
        assertThat(t101.get("estado").asText()).isEqualTo("CORTE");
        assertThat(t101.get("causaId").asText()).isEqualTo(lastGasp.id().toString());
        assertThat(Instant.parse(t101.get("causaEmitidoEn").asText())).isEqualTo(lastGasp.emitidoEn());
    }

    @Test
    void unTransformadorSinCambiosNoTraeCausa() throws Exception {
        JsonNode t102 = transformador("T-102");
        assertThat(t102.get("estado").asText()).isEqualTo("NORMAL");
        assertThat(t102.get("causaId").isNull()).isTrue();
    }
}
