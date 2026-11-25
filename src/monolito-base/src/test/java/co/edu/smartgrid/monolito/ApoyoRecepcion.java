package co.edu.smartgrid.monolito;

import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.LoteDatagramas;
import co.edu.smartgrid.comun.modelo.RespuestaLote;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Utilidades de prueba: construir datagramas y enviar lotes como lo haría un emisor (sin sesión). */
final class ApoyoRecepcion {

    static final Instant T0 = Instant.parse("2025-01-01T00:00:00Z");

    private ApoyoRecepcion() { }

    static Datagrama dg(String dispositivo, String transformador, int segundos, String codigo) {
        Instant ts = T0.plusSeconds(segundos);
        return new Datagrama(UUID.randomUUID(), dispositivo, transformador, ts, new BigDecimal("120.0"),
                new BigDecimal("0.500"), new BigDecimal("1000.000"), codigo, ts);
    }

    static Datagrama dg(String dispositivo, String transformador, int segundos) {
        return dg(dispositivo, transformador, segundos, "NORMAL");
    }

    /** Los 9 dispositivos de T-101 (8 medidores y el macromedidor) en el segundo indicado, con código NORMAL. */
    static List<Datagrama> transformador101(int segundos) {
        return List.of(dg("SM-0001", "T-101", segundos), dg("SM-0002", "T-101", segundos),
                dg("SM-0003", "T-101", segundos), dg("SM-0004", "T-101", segundos), dg("SM-0005", "T-101", segundos),
                dg("SM-0006", "T-101", segundos), dg("SM-0007", "T-101", segundos), dg("SM-0008", "T-101", segundos),
                dg("MACRO-T-101", "T-101", segundos));
    }

    static MvcResult postLote(MockMvc mvc, ObjectMapper json, String cuerpo) throws Exception {
        return mvc.perform(post("/api/v1/datagramas/lote").contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andReturn();
    }

    static RespuestaLote enviar(MockMvc mvc, ObjectMapper json, UUID loteId, List<Datagrama> datagramas)
            throws Exception {
        MvcResult r = postLote(mvc, json, json.writeValueAsString(new LoteDatagramas(loteId, Instant.now(), datagramas)));
        if (r.getResponse().getStatus() != 200) {
            throw new AssertionError("HTTP " + r.getResponse().getStatus() + ": " + r.getResponse().getContentAsString());
        }
        return json.readValue(r.getResponse().getContentAsString(), RespuestaLote.class);
    }

    static RespuestaLote enviar(MockMvc mvc, ObjectMapper json, List<Datagrama> datagramas) throws Exception {
        return enviar(mvc, json, UUID.randomUUID(), datagramas);
    }
}
