package co.edu.smartgrid.monolito;

import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.comun.modelo.EstadoOperativo;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.comun.modelo.RespuestaReporte;
import co.edu.smartgrid.comun.topologia.CargadorEventosCuadrillas;
import co.edu.smartgrid.monolito.estado.CurrentStatusCache;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static co.edu.smartgrid.comun.modelo.EstadoOperativo.ADVERTENCIA;
import static co.edu.smartgrid.comun.modelo.EstadoOperativo.CORTE;
import static co.edu.smartgrid.comun.modelo.EstadoOperativo.NORMAL;
import static co.edu.smartgrid.comun.modelo.EstadoOperativo.SOSPECHA_FRAUDE;
import static co.edu.smartgrid.monolito.ApoyoRecepcion.T0;
import static co.edu.smartgrid.monolito.ApoyoRecepcion.dg;
import static co.edu.smartgrid.monolito.ApoyoRecepcion.enviar;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Reportes de campo (contrato): catálogo cerrado, idempotencia y efecto sobre el estado con su retención. */
@AutoConfigureMockMvc
class ReporteCampoTest extends PruebaConBd {

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper json;
    @Autowired
    CurrentStatusCache cache;

    @BeforeEach
    void limpiar() {
        limpiarOperacion();
    }

    private static ReporteCampo reporte(String codigo, String transformador, String medidor, int segundos) {
        return new ReporteCampo(UUID.randomUUID(), "CUAD-03", transformador, medidor, codigo, T0.plusSeconds(segundos),
                T0.plusSeconds(segundos + 2), null);
    }

    private RespuestaReporte enviarReporte(ReporteCampo r) throws Exception {
        return enviarJson(json.writeValueAsString(r));
    }

    private RespuestaReporte enviarJson(String cuerpo) throws Exception {
        var res = mvc.perform(post("/api/v1/reportes-campo").contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andReturn().getResponse();
        if (res.getStatus() != 200) {
            throw new AssertionError("HTTP " + res.getStatus() + ": " + res.getContentAsString());
        }
        return json.readValue(res.getContentAsString(), RespuestaReporte.class);
    }

    private EstadoOperativo enBd(String tipo, String id) {
        List<String> r = jdbc.queryForList("SELECT estado FROM operacion.estado_actual WHERE tipo_elemento = ? "
                + "AND elemento_id = ?", String.class, tipo, id);
        return r.isEmpty() ? NORMAL : EstadoOperativo.valueOf(r.get(0));
    }

    // ---- aceptación ---------------------------------------------------------------------------------------------

    @Test
    void unReporteDelCatalogoSeAceptaYQuedaComoEvento() throws Exception {
        ReporteCampo r = new ReporteCampo(UUID.randomUUID(), "CUAD-03", "T-101", "SM-0002", "FUSIBLE_PRIMARIO_FUNDIDO",
                Instant.parse("2025-01-14T09:30:00Z"), Instant.parse("2025-01-14T09:30:02Z"), "REP-2025-0104");
        RespuestaReporte resp = enviarReporte(r);
        assertThat(resp.resultado()).isEqualTo("ACEPTADO");
        assertThat(resp.id()).isEqualTo(r.id());
        assertThat(resp.motivo()).isNull();

        Map<String, Object> e = jdbc.queryForMap("SELECT * FROM operacion.evento WHERE evento_id = ?", r.id());
        assertThat(e.get("origen")).isEqualTo("REPORTE_CAMPO");
        assertThat(e.get("codigo")).isEqualTo("FUSIBLE_PRIMARIO_FUNDIDO");
        assertThat(e.get("desconocido")).isEqualTo(false);
        assertThat(e.get("categoria")).isEqualTo("TECNICO");        // el sistema asigna categoría y prioridad
        assertThat(e.get("prioridad")).isEqualTo("Alta");
        assertThat(e.get("estado_resultante")).isEqualTo("CORTE");
        assertThat(e.get("cuadrilla_id")).isEqualTo("CUAD-03");
        assertThat(e.get("referencia_externa")).isEqualTo("REP-2025-0104");
        assertThat(e.get("dispositivo_id")).isEqualTo("SM-0002");
        assertThat(((Timestamp) e.get("ocurrido_en")).toInstant()).isEqualTo(Instant.parse("2025-01-14T09:30:00Z"));
    }

    @Test
    void elReporteSeReenviaYResponde_DUPLICADO_sinTocarNada() throws Exception {
        ReporteCampo r = reporte("FUSIBLE_PRIMARIO_FUNDIDO", "T-101", "SM-0002", 30);
        assertThat(enviarReporte(r).resultado()).isEqualTo("ACEPTADO");
        long cambios = contar("operacion.cambio_estado");
        RespuestaReporte segunda = enviarReporte(r);
        assertThat(segunda.resultado()).isEqualTo("DUPLICADO");
        assertThat(segunda.id()).isEqualTo(r.id());
        assertThat(contar("operacion.evento")).isEqualTo(1);
        assertThat(contar("operacion.cambio_estado")).isEqualTo(cambios);
    }

    // ---- efecto sobre el estado ------------------------------------------------------------------------------------

    @Test
    void unReporteDeCorteAplicaAlMedidorIndicadoYTerminaCuandoVuelveATransmitir() throws Exception {
        enviarReporte(reporte("FUSIBLE_PRIMARIO_FUNDIDO", "T-101", "SM-0002", 30));
        assertThat(cache.estadoDispositivo("SM-0002")).isEqualTo(CORTE);
        assertThat(cache.transformador("T-101").estado()).isEqualTo(CORTE);
        assertThat(cache.circuito("MT-01").estado()).isEqualTo(CORTE);
        assertThat(enBd("DISPOSITIVO", "SM-0002")).isEqualTo(CORTE);
        assertThat(enBd("CIRCUITO", "MT-01")).isEqualTo(CORTE);
        assertThat(jdbc.queryForObject("SELECT causa_id FROM operacion.cambio_estado WHERE tipo_elemento = 'CIRCUITO'",
                UUID.class)).isNotNull();

        enviar(mvc, json, List.of(dg("SM-0002", "T-101", 90, "NORMAL")));       // el dispositivo vuelve a transmitir
        assertThat(cache.estadoDispositivo("SM-0002")).isEqualTo(NORMAL);
        assertThat(cache.circuito("MT-01").estado()).isEqualTo(NORMAL);
    }

    /**
     * Caso de la prueba de humo: el reporte reproducido del CSV llevaba una fecha histórica posterior a las lecturas
     * simuladas y la ingesta las descartaba por anteriores al estado vigente, así que el corte no terminaba. Con la
     * fecha simulada de emisión (y la histórica solo como trazabilidad) las lecturas posteriores lo terminan.
     */
    @Test
    void unFusibleReproducidoDelCsvConFechaSimuladaTerminaConLasLecturasSiguientes() throws Exception {
        Instant historica = Instant.parse("2025-01-14T09:30:00Z");
        ReporteCampo r = new ReporteCampo(UUID.randomUUID(), "CUAD-03", "T-101", "SM-0002", "FUSIBLE_PRIMARIO_FUNDIDO",
                T0.plusSeconds(30), T0.plusSeconds(30), "REP-2025-0104", historica);
        assertThat(enviarReporte(r).resultado()).isEqualTo("ACEPTADO");
        assertThat(cache.estadoDispositivo("SM-0002")).isEqualTo(CORTE);
        assertThat(((Timestamp) jdbc.queryForMap("SELECT ocurrido_en FROM operacion.evento").get("ocurrido_en"))
                .toInstant()).isEqualTo(T0.plusSeconds(30));          // la fecha del evento es la simulada

        enviar(mvc, json, List.of(dg("SM-0002", "T-101", 60, "NORMAL")));    // lectura del tick siguiente
        assertThat(cache.estadoDispositivo("SM-0002")).isEqualTo(NORMAL);
        assertThat(cache.transformador("T-101").estado()).isEqualTo(NORMAL);
        assertThat(cache.circuito("MT-01").estado()).isEqualTo(NORMAL);
        assertThat(enBd("CIRCUITO", "MT-01")).isEqualTo(NORMAL);
    }

    @Test
    void unaLecturaConElMismoInstanteQueElReporteNoTerminaElCorteSoloUnaPosterior() throws Exception {
        enviarReporte(reporte("FUSIBLE_PRIMARIO_FUNDIDO", "T-101", "SM-0002", 30));
        enviar(mvc, json, List.of(dg("SM-0002", "T-101", 30, "NORMAL")));    // mismo instante: no lo termina
        assertThat(cache.estadoDispositivo("SM-0002")).isEqualTo(CORTE);
        assertThat(enBd("DISPOSITIVO", "SM-0002")).isEqualTo(CORTE);
        enviar(mvc, json, List.of(dg("SM-0002", "T-101", 60, "NORMAL")));    // estrictamente posterior: sí
        assertThat(cache.estadoDispositivo("SM-0002")).isEqualTo(NORMAL);
    }

    @Test
    void conLaFechaHistoricaPosteriorALasLecturasElCorteNoTermina() throws Exception {
        // lo que ocurría antes del ajuste: documenta por qué el simulador ya no envía la fecha del CSV como ocurridoEn
        enviarReporte(reporte("FUSIBLE_PRIMARIO_FUNDIDO", "T-101", "SM-0002", 10_000));
        enviar(mvc, json, List.of(dg("SM-0002", "T-101", 60, "NORMAL")));
        assertThat(cache.estadoDispositivo("SM-0002")).isEqualTo(CORTE);
    }

    @Test
    void sinMedidorElEstadoSeAplicaAlMacromedidorDelTransformador() throws Exception {
        enviarReporte(reporte("FUSIBLE_PRIMARIO_FUNDIDO", "T-102", null, 30));
        assertThat(cache.estadoDispositivo("MACRO-T-102")).isEqualTo(CORTE);
        assertThat(enBd("DISPOSITIVO", "MACRO-T-102")).isEqualTo(CORTE);
        assertThat(cache.transformador("T-102").estado()).isEqualTo(CORTE);
        assertThat(jdbc.queryForObject("SELECT dispositivo_id IS NULL FROM operacion.evento", Boolean.class)).isTrue();
    }

    @Test
    void unReporteDeFraudeEsPersistente() throws Exception {
        enviarReporte(reporte("DERIVACION_CLANDESTINA_BYPASS", "T-102", "SM-0010", 30));
        enviar(mvc, json, List.of(dg("SM-0010", "T-102", 60, "NORMAL"), dg("SM-0010", "T-102", 90, "NORMAL")));
        assertThat(cache.estadoDispositivo("SM-0010")).isEqualTo(SOSPECHA_FRAUDE);
        assertThat(cache.transformador("T-102").estado()).isEqualTo(SOSPECHA_FRAUDE);
        assertThat(enBd("CIRCUITO", "MT-01")).isEqualTo(SOSPECHA_FRAUDE);
    }

    @Test
    void unReporteTransitorioLoLimpiaLaSiguienteLecturaNormal() throws Exception {
        enviarReporte(reporte("ACEITE_DIELECTRICO_DEGRADADO", "T-101", null, 30));
        assertThat(cache.transformador("T-101").estado()).isEqualTo(ADVERTENCIA);
        enviar(mvc, json, List.of(dg("MACRO-T-101", "T-101", 60, "NORMAL")));
        assertThat(cache.transformador("T-101").estado()).isEqualTo(NORMAL);
    }

    @Test
    void unReporteAnteriorALaUltimaTransmisionYaNoCambiaElEstadoPeroQuedaRegistrado() throws Exception {
        enviar(mvc, json, List.of(dg("SM-0002", "T-101", 100, "NORMAL")));
        ReporteCampo viejo = reporte("FUSIBLE_PRIMARIO_FUNDIDO", "T-101", "SM-0002", 50);
        assertThat(enviarReporte(viejo).resultado()).isEqualTo("ACEPTADO");
        assertThat(cache.estadoDispositivo("SM-0002")).isEqualTo(NORMAL);
        assertThat(contar("operacion.estado_actual")).isZero();
        assertThat(contar("operacion.evento")).isEqualTo(1);
    }

    // ---- rechazos ---------------------------------------------------------------------------------------------------

    @Test
    void textoLibreOCodigoFueraDelCatalogoSeRechaza() throws Exception {
        RespuestaReporte libre = enviarReporte(reporte("fusible primario fundido", "T-101", "SM-0002", 30));
        assertThat(libre.resultado()).isEqualTo("RECHAZADO");
        assertThat(libre.motivo()).contains("fuera del catálogo");
        assertThat(enviarReporte(reporte("CODIGO_INVENTADO", "T-101", null, 30)).resultado()).isEqualTo("RECHAZADO");
        assertThat(contar("operacion.evento")).isZero();
        assertThat(contar("operacion.estado_actual")).isZero();
    }

    @Test
    void transformadorOMedidorInexistenteSeRechaza() throws Exception {
        assertThat(enviarReporte(reporte("FUSIBLE_PRIMARIO_FUNDIDO", "T-999", null, 30)).motivo())
                .contains("transformador inexistente");
        assertThat(enviarReporte(reporte("FUSIBLE_PRIMARIO_FUNDIDO", "T-101", "SM-9999", 30)).resultado())
                .isEqualTo("RECHAZADO");
        // medidor de otro transformador
        assertThat(enviarReporte(reporte("FUSIBLE_PRIMARIO_FUNDIDO", "T-101", "SM-0010", 30)).resultado())
                .isEqualTo("RECHAZADO");
        // el id de eventos_cuadrillas.csv sin normalizar: la ingesta no lo corrige
        assertThat(enviarReporte(reporte("SELLO_ROTO_BORNERA_MANIPULADA", "T-101", "MACRO-T101", 30)).resultado())
                .isEqualTo("RECHAZADO");
        assertThat(contar("operacion.evento")).isZero();
    }

    @Test
    void camposAusentesOMalFormadosSeRechazanConId() throws Exception {
        ObjectNode sinCuadrilla = (ObjectNode) json.valueToTree(reporte("FUSIBLE_PRIMARIO_FUNDIDO", "T-101", null, 30));
        sinCuadrilla.remove("cuadrillaId");
        assertThat(enviarJson(sinCuadrilla.toString()).motivo()).contains("cuadrillaId");

        ObjectNode sinId = (ObjectNode) json.valueToTree(reporte("FUSIBLE_PRIMARIO_FUNDIDO", "T-101", null, 30));
        sinId.remove("id");
        RespuestaReporte r = enviarJson(sinId.toString());
        assertThat(r.resultado()).isEqualTo("RECHAZADO");
        assertThat(r.id()).isNull();

        ObjectNode fechaMala = (ObjectNode) json.valueToTree(reporte("FUSIBLE_PRIMARIO_FUNDIDO", "T-101", null, 30));
        fechaMala.put("ocurridoEn", "ayer");
        RespuestaReporte f = enviarJson(fechaMala.toString());
        assertThat(f.resultado()).isEqualTo("RECHAZADO");
        assertThat(f.id()).isNotNull();                              // el id sí era legible
        assertThat(contar("operacion.evento")).isZero();
    }

    @Test
    void unCuerpoQueNoEsUnObjetoJsonDa400() throws Exception {
        assertThat(mvc.perform(post("/api/v1/reportes-campo").contentType(MediaType.APPLICATION_JSON).content("[1]"))
                .andReturn().getResponse().getStatus()).isEqualTo(400);
        assertThat(mvc.perform(post("/api/v1/reportes-campo").contentType(MediaType.APPLICATION_JSON).content("no json"))
                .andReturn().getResponse().getStatus()).isEqualTo(400);
    }

    // ---- reproducción de eventos_cuadrillas.csv ----------------------------------------------------------------------

    @Autowired
    co.edu.smartgrid.comun.topologia.Topologia topologia;

    @Test
    void elCsvDeCuadrillasCorregidoPorElCargadorSeAceptaCompleto() throws Exception {
        Path csv = Path.of(System.getProperty("smartgrid.data-dir"), "eventos_cuadrillas.csv");
        // el cargador de comun descarta el medidor que no pertenece al transformador (docs/calidad-datos.md)
        List<ReporteCampo> reportes = CargadorEventosCuadrillas.cargar(csv, CatalogoEventosCampo.porDefecto(), topologia);
        assertThat(reportes).hasSize(7);
        for (ReporteCampo r : reportes) {
            assertThat(enviarReporte(r).resultado()).as(r.referenciaExterna()).isEqualTo("ACEPTADO");
        }
        assertThat(contar("operacion.evento")).isEqualTo(7);
        assertThat(jdbc.queryForObject("SELECT dispositivo_id FROM operacion.evento WHERE referencia_externa = "
                + "'REP-2025-1020'", String.class)).isEqualTo("MACRO-T-101");   // normalizado por el cargador
        assertThat(jdbc.queryForObject("SELECT count(*) FROM operacion.evento WHERE dispositivo_id IS NULL", Long.class))
                .isEqualTo(3);                                                  // los tres sin medidor
        assertThat(jdbc.queryForObject("SELECT count(*) FROM operacion.evento WHERE categoria = 'FRAUDE'", Long.class))
                .isEqualTo(5);
        // el estado de los tres va al macromedidor de T-412, T-308 y T-205 (fraude, persistente)
        for (String t : List.of("T-412", "T-308", "T-205", "T-102", "T-115")) {
            assertThat(cache.transformador(t).estado()).as(t).isEqualTo(SOSPECHA_FRAUDE);
        }
        assertThat(cache.estadoDispositivo("MACRO-T-412")).isEqualTo(SOSPECHA_FRAUDE);
        assertThat(cache.circuito("MT-01").estado()).isEqualTo(CORTE);              // fusible de T-101 (más severo)
        for (String c : List.of("MT-02", "MT-03", "MT-04")) {
            assertThat(cache.circuito(c).estado()).as(c).isEqualTo(SOSPECHA_FRAUDE);
        }
    }

    @Test
    void laIngestaSigueRechazandoUnMedidorInconsistenteSinCorregirlo() throws Exception {
        RespuestaReporte r = enviarReporte(reporte("DERIVACION_NO_AUTORIZADA_ACOMETIDA", "T-308", "SM-0348", 30));
        assertThat(r.resultado()).isEqualTo("RECHAZADO");     // SM-0348 es de T-304 (RF1.2)
        assertThat(r.motivo()).contains("otro transformador");
        assertThat(contar("operacion.evento")).isZero();
    }
}
