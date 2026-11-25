package co.edu.smartgrid.monolito;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static co.edu.smartgrid.monolito.ApoyoRecepcion.dg;
import static co.edu.smartgrid.monolito.ApoyoRecepcion.enviar;
import static co.edu.smartgrid.monolito.ApoyoRecepcion.transformador101;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** Actuator y Micrometer: timers de procesamiento por lote y contadores (solo el administrador los consulta). */
@AutoConfigureMockMvc
class MetricasTest extends PruebaConBd {

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper json;

    @BeforeEach
    void limpiar() {
        limpiarOperacion();
    }

    private JsonNode metrica(String nombre, String... etiquetas) throws Exception {
        var req = get("/actuator/metrics/" + nombre).with(user("admin").roles("ADMINISTRADOR"));
        for (String e : etiquetas) {
            req = req.param("tag", e);
        }
        var res = mvc.perform(req).andReturn().getResponse();
        assertThat(res.getStatus()).as(nombre).isEqualTo(200);
        return json.readTree(res.getContentAsString());
    }

    private static double valor(JsonNode m, String estadistica) {
        for (JsonNode x : m.get("measurements")) {
            if (x.get("statistic").asText().equals(estadistica)) {
                return x.get("value").asDouble();
            }
        }
        throw new AssertionError("sin " + estadistica + " en " + m);
    }

    @Test
    void cadaLoteMideSuTiempoTotalYPorEtapa() throws Exception {
        double total0 = valor(metrica("monolito.lote.procesamiento", "etapa:total"), "COUNT");
        enviar(mvc, json, transformador101(30));
        enviar(mvc, json, List.of(dg("SM-0001", "T-101", 60, "LAST_GASP")));
        assertThat(valor(metrica("monolito.lote.procesamiento", "etapa:total"), "COUNT")).isEqualTo(total0 + 2);
        assertThat(valor(metrica("monolito.lote.procesamiento", "etapa:total"), "TOTAL_TIME")).isPositive();
        assertThat(valor(metrica("monolito.lote.procesamiento", "etapa:insercion"), "COUNT")).isGreaterThanOrEqualTo(2);
        assertThat(valor(metrica("monolito.lote.procesamiento", "etapa:estado"), "COUNT")).isGreaterThanOrEqualTo(2);
    }

    @Test
    void cuentaDatagramasPorResultadoYCodigosDesconocidos() throws Exception {
        enviar(mvc, json, transformador101(10));   // registra los contadores por resultado
        double acept0 = valor(metrica("monolito.datagramas", "resultado:aceptado"), "COUNT");
        double desc0 = valor(metrica("monolito.eventos.desconocidos"), "COUNT");
        var d = dg("SM-0001", "T-101", 30, "EVENTO_NUEVO");
        enviar(mvc, json, List.of(d));
        enviar(mvc, json, List.of(d));                                      // duplicado
        assertThat(valor(metrica("monolito.datagramas", "resultado:aceptado"), "COUNT")).isEqualTo(acept0 + 1);
        assertThat(valor(metrica("monolito.datagramas", "resultado:duplicado"), "COUNT")).isGreaterThanOrEqualTo(1);
        assertThat(valor(metrica("monolito.eventos.desconocidos"), "COUNT")).isEqualTo(desc0 + 1);
    }

    @Test
    void lasMetricasSoloLasVeElAdministrador() throws Exception {
        assertThat(mvc.perform(get("/actuator/metrics/monolito.datagramas").with(user("op01").roles("OPERADOR")))
                .andReturn().getResponse().getStatus()).isEqualTo(403);
    }
}
