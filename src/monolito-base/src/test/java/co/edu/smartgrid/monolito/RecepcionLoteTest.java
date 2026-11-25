package co.edu.smartgrid.monolito;

import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.LoteDatagramas;
import co.edu.smartgrid.comun.modelo.RespuestaLote;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static co.edu.smartgrid.monolito.ApoyoRecepcion.T0;
import static co.edu.smartgrid.monolito.ApoyoRecepcion.dg;
import static co.edu.smartgrid.monolito.ApoyoRecepcion.enviar;
import static co.edu.smartgrid.monolito.ApoyoRecepcion.postLote;
import static co.edu.smartgrid.monolito.ApoyoRecepcion.transformador101;
import static org.assertj.core.api.Assertions.assertThat;

/** Recepción de lotes (contrato): idempotencia, validación RF1.2, sintéticos y errores de la petición. */
@AutoConfigureMockMvc
class RecepcionLoteTest extends PruebaConBd {

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper json;

    @BeforeEach
    void limpiar() {
        limpiarOperacion();
    }

    // ---- aceptación y persistencia -----------------------------------------------------------------------------

    @Test
    void unLoteNuevoSeAceptaYSePersisteConLaHoraDeRecepcionDelBackend() throws Exception {
        UUID loteId = UUID.randomUUID();
        Instant antes = Instant.now();
        RespuestaLote r = enviar(mvc, json, loteId, transformador101(30));
        Instant despues = Instant.now();

        assertThat(r.loteId()).isEqualTo(loteId);
        assertThat(r.aceptados()).hasSize(9);
        assertThat(r.duplicados()).isEmpty();
        assertThat(r.rechazados()).isEmpty();
        assertThat(contar("operacion.lectura")).isEqualTo(9);

        Map<String, Object> f = jdbc.queryForMap("SELECT * FROM operacion.lectura WHERE dispositivo_id = 'SM-0001'");
        assertThat(f.get("lote_id")).isEqualTo(loteId);
        assertThat(f.get("transformador_id")).isEqualTo("T-101");
        assertThat(f.get("potencia_w")).isEqualTo(500);                       // 0.500 kW → vatios enteros
        assertThat(f.get("codigo_evento")).isEqualTo("NORMAL");
        assertThat(((Timestamp) f.get("ts")).toInstant()).isEqualTo(T0.plusSeconds(30));   // instante de la medición
        assertThat(((Timestamp) f.get("emitido_en")).toInstant()).isEqualTo(T0.plusSeconds(30));  // reloj del emisor
        Instant recibido = ((Timestamp) f.get("recibido_en")).toInstant();
        assertThat(recibido).isBetween(antes.minusMillis(5), despues.plusMillis(5));     // lo fija el backend
        assertThat(f.get("persistido_en")).isNotNull();       // reloj de la base: puede diferir del de la JVM en Docker
    }

    @Test
    void reenviarElMismoLoteDaDuplicadoYNoDuplicaNada() throws Exception {
        UUID loteId = UUID.randomUUID();
        List<Datagrama> ds = transformador101(30);
        RespuestaLote primera = enviar(mvc, json, loteId, ds);
        RespuestaLote segunda = enviar(mvc, json, loteId, ds);

        assertThat(primera.aceptados()).hasSize(9);
        assertThat(segunda.aceptados()).isEmpty();
        assertThat(segunda.duplicados()).containsExactlyInAnyOrderElementsOf(primera.aceptados());
        assertThat(segunda.rechazados()).isEmpty();
        assertThat(contar("operacion.lectura")).isEqualTo(9);
    }

    @Test
    void unReenvioParcialAceptaSoloLoNuevo() throws Exception {
        List<Datagrama> viejos = transformador101(30);
        enviar(mvc, json, viejos);
        List<Datagrama> mezcla = new ArrayList<>(viejos.subList(0, 3));
        List<Datagrama> nuevos = transformador101(60).subList(0, 2);
        mezcla.addAll(nuevos);
        RespuestaLote r = enviar(mvc, json, mezcla);

        assertThat(r.duplicados()).containsExactlyInAnyOrder(viejos.get(0).id(), viejos.get(1).id(), viejos.get(2).id());
        assertThat(r.aceptados()).containsExactlyInAnyOrder(nuevos.get(0).id(), nuevos.get(1).id());
        assertThat(contar("operacion.lectura")).isEqualTo(11);
    }

    @Test
    void unDatagramaRepetidoDentroDelMismoLoteSeAceptaUnaVez() throws Exception {
        Datagrama d = dg("SM-0001", "T-101", 30);
        RespuestaLote r = enviar(mvc, json, List.of(d, d));
        assertThat(r.aceptados()).containsExactly(d.id());
        assertThat(r.duplicados()).containsExactly(d.id());
        assertThat(contar("operacion.lectura")).isEqualTo(1);
    }

    // ---- validación de dispositivos (RF1.2) ----------------------------------------------------------------------

    @Test
    void unDispositivoInexistenteSeRechazaSinImpedirLosDemas() throws Exception {
        Datagrama bueno = dg("SM-0001", "T-101", 30);
        Datagrama inexistente = dg("SM-9999", "T-101", 30);
        Datagrama sinNormalizar = dg("MACRO-T101", "T-101", 30);      // el id de eventos_cuadrillas.csv, sin guion
        Datagrama deOtroTransformador = dg("SM-0001", "T-102", 30);
        Datagrama transformadorInexistente = dg("SM-0001", "T-999", 30);
        RespuestaLote r = enviar(mvc, json,
                List.of(bueno, inexistente, sinNormalizar, deOtroTransformador, transformadorInexistente));

        assertThat(r.aceptados()).containsExactly(bueno.id());
        assertThat(r.rechazados()).extracting(RespuestaLote.Rechazo::id).containsExactlyInAnyOrder(
                inexistente.id(), sinNormalizar.id(), deOtroTransformador.id(), transformadorInexistente.id());
        assertThat(r.rechazados().stream().filter(x -> x.id().equals(inexistente.id())).findFirst().get().motivo())
                .contains("medidorId desconocido");
        assertThat(r.rechazados().stream().filter(x -> x.id().equals(deOtroTransformador.id())).findFirst().get().motivo())
                .contains("no pertenece");
        assertThat(contar("operacion.lectura")).isEqualTo(1);
    }

    @Test
    void unSinteticoSeAceptaSiSuTransformadorExisteYSeRechazaSiNo() throws Exception {
        Datagrama syn = dg("SYN-T-101-0007", "T-101", 30);
        Datagrama synDeOtro = dg("SYN-T-101-0007", "T-102", 30);
        Datagrama synSinTransformador = dg("SYN-T-999-0001", "T-999", 30);
        RespuestaLote r = enviar(mvc, json, List.of(syn, synDeOtro, synSinTransformador));
        assertThat(r.aceptados()).containsExactly(syn.id());
        assertThat(r.rechazados()).hasSize(2);
        assertThat(jdbc.queryForObject("SELECT dispositivo_id FROM operacion.lectura WHERE datagrama_id = ?",
                String.class, syn.id())).isEqualTo("SYN-T-101-0007");
    }

    // ---- datagramas mal formados ---------------------------------------------------------------------------------

    @Test
    void camposAusentesOMalFormadosSeRechazanPorDatagramaConIdNuloSiNoEsLegible() throws Exception {
        Datagrama bueno = dg("SM-0001", "T-101", 30);
        ObjectNode sinId = (ObjectNode) json.valueToTree(dg("SM-0002", "T-101", 30));
        sinId.remove("id");
        ObjectNode idMalo = (ObjectNode) json.valueToTree(dg("SM-0003", "T-101", 30));
        idMalo.put("id", "no-es-un-uuid");
        Datagrama sinTimestamp = dg("SM-0004", "T-101", 30);
        ObjectNode sinTs = (ObjectNode) json.valueToTree(sinTimestamp);
        sinTs.remove("timestamp");
        ObjectNode voltajeTexto = (ObjectNode) json.valueToTree(dg("SM-0005", "T-101", 30));
        voltajeTexto.put("voltajeRms", "abc");
        Datagrama sinCodigo = dg("SM-0006", "T-101", 30, "");
        Datagrama potenciaGigante = new Datagrama(UUID.randomUUID(), "SM-0007", "T-101", T0, new java.math.BigDecimal("120"),
                new java.math.BigDecimal("99999999999"), new java.math.BigDecimal("1"), "NORMAL", T0);

        ObjectNode lote = json.createObjectNode();
        lote.put("loteId", UUID.randomUUID().toString());
        var arr = lote.putArray("datagramas");
        arr.add(json.valueToTree(bueno));
        arr.add(sinId);
        arr.add(idMalo);
        arr.add(sinTs);
        arr.add(voltajeTexto);
        arr.add(json.valueToTree(sinCodigo));
        arr.add(json.valueToTree(potenciaGigante));
        arr.add("no es un objeto");
        var res = postLote(mvc, json, lote.toString()).getResponse();
        assertThat(res.getStatus()).isEqualTo(200);
        RespuestaLote r = json.readValue(res.getContentAsString(), RespuestaLote.class);

        assertThat(r.aceptados()).containsExactly(bueno.id());
        assertThat(r.rechazados()).hasSize(7);
        assertThat(r.rechazados().stream().filter(x -> x.id() == null)).hasSize(3);   // sin id legible: sinId, idMalo, texto
        assertThat(r.rechazados()).extracting(RespuestaLote.Rechazo::id).contains(sinTimestamp.id(), sinCodigo.id(),
                potenciaGigante.id(), UUID.fromString(voltajeTexto.get("id").asText()));
        assertThat(contar("operacion.lectura")).isEqualTo(1);
    }

    // ---- errores de la petición completa ----------------------------------------------------------------------------

    @Test
    void unaPeticionQueNoEsUnLoteDa400() throws Exception {
        assertThat(postLote(mvc, json, "esto no es json").getResponse().getStatus()).isEqualTo(400);
        assertThat(postLote(mvc, json, "[1,2,3]").getResponse().getStatus()).isEqualTo(400);
        assertThat(postLote(mvc, json, "{\"datagramas\":[]}").getResponse().getStatus()).isEqualTo(400);   // sin loteId
        String sinDatagramas = "{\"loteId\":\"" + UUID.randomUUID() + "\"}";
        assertThat(postLote(mvc, json, sinDatagramas).getResponse().getStatus()).isEqualTo(400);
        String vacio = "{\"loteId\":\"" + UUID.randomUUID() + "\",\"datagramas\":[]}";
        assertThat(postLote(mvc, json, vacio).getResponse().getStatus()).isEqualTo(400);
        String loteIdMalo = "{\"loteId\":\"x\",\"datagramas\":[{}]}";
        assertThat(postLote(mvc, json, loteIdMalo).getResponse().getStatus()).isEqualTo(400);
        assertThat(contar("operacion.lectura")).isZero();
    }

    @Test
    void elMaximoEsDe1000DatagramasPorLote() throws Exception {
        List<Datagrama> mil = new ArrayList<>();
        for (int i = 1; i <= LoteDatagramas.TAMANO_MAXIMO; i++) {
            mil.add(dg("SYN-T-101-" + String.format("%04d", i), "T-101", 30));
        }
        RespuestaLote r = enviar(mvc, json, mil);
        assertThat(r.aceptados()).hasSize(1000);
        assertThat(contar("operacion.lectura")).isEqualTo(1000);

        List<Datagrama> milUno = new ArrayList<>(mil);
        milUno.add(dg("SM-0001", "T-101", 60));
        var res = postLote(mvc, json, json.writeValueAsString(new LoteDatagramas(UUID.randomUUID(), Instant.now(), milUno)))
                .getResponse();
        assertThat(res.getStatus()).isEqualTo(400);
        assertThat(res.getContentAsString()).contains("1001").contains("1000");
        assertThat(contar("operacion.lectura")).isEqualTo(1000);   // el lote rechazado no dejó nada
    }

    @Test
    void elContentTypeDebeSerJsonYSinoSeResponde415() throws Exception {
        var res = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .post("/api/v1/datagramas/lote").contentType("text/plain").content("x")).andReturn().getResponse();
        assertThat(res.getStatus()).isEqualTo(415);
    }

    // ---- un código desconocido no rechaza el datagrama (ADR 0008) ------------------------------------------------

    @Test
    void unCodigoDeEventoDesconocidoSePersisteSeRegistraYNoCambiaElEstado() throws Exception {
        Datagrama d = dg("SM-0001", "T-101", 30, "EVENTO_NUEVO");
        RespuestaLote r = enviar(mvc, json, List.of(d));
        assertThat(r.aceptados()).containsExactly(d.id());
        assertThat(jdbc.queryForObject("SELECT codigo_evento FROM operacion.lectura WHERE datagrama_id = ?", String.class,
                d.id())).isEqualTo("EVENTO_NUEVO");                 // la lectura conserva el código recibido
        Map<String, Object> e = jdbc.queryForMap("SELECT * FROM operacion.evento WHERE evento_id = ?", d.id());
        assertThat(e.get("codigo")).isEqualTo("CODIGO_DESCONOCIDO");
        assertThat(e.get("desconocido")).isEqualTo(true);
        assertThat(e.get("prioridad")).isEqualTo("Media");
        assertThat(e.get("estado_resultante")).isEqualTo("NORMAL");
        assertThat(contar("operacion.estado_actual")).isZero();
        assertThat(contar("operacion.cambio_estado")).isZero();
    }

    @Test
    void soloLosCodigosDistintosDeNormalVanAEvento() throws Exception {
        enviar(mvc, json, transformador101(30));
        assertThat(contar("operacion.evento")).isZero();
        enviar(mvc, json, List.of(dg("SM-0001", "T-101", 60, "VOLTAGE_SAG")));
        Map<String, Object> e = jdbc.queryForMap("SELECT * FROM operacion.evento");
        assertThat(e.get("origen")).isEqualTo("DATAGRAMA");
        assertThat(e.get("codigo")).isEqualTo("VOLTAGE_SAG");
        assertThat(e.get("desconocido")).isEqualTo(false);
        assertThat(e.get("categoria")).isEqualTo("TECNICO");
        assertThat(e.get("prioridad")).isEqualTo("Media");
        assertThat(e.get("estado_resultante")).isEqualTo("ADVERTENCIA");
        assertThat(e.get("dispositivo_id")).isEqualTo("SM-0001");
        assertThat(e.get("transformador_id")).isEqualTo("T-101");
    }
}
