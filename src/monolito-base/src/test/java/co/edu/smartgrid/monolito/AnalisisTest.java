package co.edu.smartgrid.monolito;

import co.edu.smartgrid.monolito.precarga.CargaMasiva;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.io.BufferedWriter;
import java.io.Reader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Análisis anual sobre una carga pequeña derivada de data/muestras/potencia_mensual.csv: la suma mensual de cada
 * dispositivo se reparte en una fila por día (potencia_w es integer y la suma de un macromedidor, ~3.67e9 W, lo desborda),
 * conservando la suma exacta. Debe dar las 960 filas de la referencia y los críticos esperados.
 */
@AutoConfigureMockMvc
class AnalisisTest extends PruebaConBd {

    private static final Path DATA = Path.of(System.getProperty("smartgrid.data-dir"));

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper json;
    @Autowired
    CargaMasiva carga;
    @TempDir
    Path tmp;

    @BeforeEach
    void cargarDatos() throws Exception {
        Path csv = tmp.resolve("telemetria-pequena.csv");
        long filas = 0;
        try (Reader r = Files.newBufferedReader(DATA.resolve("muestras/potencia_mensual.csv"));
             CSVParser p = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build().parse(r);
             BufferedWriter w = Files.newBufferedWriter(csv, StandardCharsets.UTF_8)) {
            w.write("meter_id,transformer_id,timestamp,voltaje_rms,potencia_activa_kw,energia_acumulada_kwh,codigo_evento\n");
            for (CSVRecord rec : p) {
                YearMonth mes = YearMonth.parse(rec.get("mes"));
                long suma = Long.parseLong(rec.get("suma_potencia_w"));
                int dias = mes.lengthOfMonth();
                long base = suma / dias;
                for (int d = 1; d <= dias; d++) {
                    long vatios = d == dias ? suma - base * (dias - 1) : base;     // el resto va en la última fila
                    assertThat(vatios).isLessThan(Integer.MAX_VALUE);
                    w.write(rec.get("meter_id") + "," + rec.get("transformer_id") + "," + mes.atDay(d) + " 00:00:00,120.0,"
                            + BigDecimal.valueOf(vatios, 3).toPlainString() + ",0,NORMAL\n");
                    filas++;
                }
            }
        }
        assertThat(carga.cargar(csv, 10_000_000, true).filas()).isEqualTo(filas);
    }

    @AfterEach
    void limpiar() {
        limpiarHistorica();
        for (String t : List.of("critico", "balance_circuito", "balance_transformador", "energia_mensual", "ejecucion")) {
            jdbc.update("DELETE FROM analitica." + t);
        }
    }

    private UUID lanzarYEsperar() throws Exception {
        var res = mvc.perform(post("/api/v1/analisis").with(user("analista").roles("ANALISTA_PERDIDAS")).with(csrf()))
                .andReturn().getResponse();
        assertThat(res.getStatus()).isEqualTo(202);
        UUID id = UUID.fromString(json.readTree(res.getContentAsString()).get("ejecucionId").asText());
        for (int i = 0; i < 600; i++) {
            JsonNode e = json.readTree(mvc.perform(get("/api/v1/analisis/" + id)
                    .with(user("analista").roles("ANALISTA_PERDIDAS"))).andReturn().getResponse().getContentAsString());
            if (!e.get("estado").asText().equals("EN_CURSO")) {
                assertThat(e.get("estado").asText()).as(e.toString()).isEqualTo("COMPLETADA");
                return id;
            }
            Thread.sleep(200);
        }
        throw new AssertionError("el análisis no terminó a tiempo");
    }

    @Test
    void elAnalisisDaLas960FilasDeLaReferenciaYLosCriticosEsperados() throws Exception {
        UUID id = lanzarYEsperar();

        Map<String, Object> e = jdbc.queryForMap("SELECT * FROM analitica.ejecucion WHERE ejecucion_id = ?", id);
        assertThat(e.get("implementacion")).isEqualTo("MONOLITO");
        assertThat(e.get("trabajadores")).isEqualTo(1);
        assertThat(e.get("estado")).isEqualTo("COMPLETADA");
        assertThat(e.get("lecturas")).isEqualTo(contar("analitica.lectura_historica"));
        assertThat(e.get("fin")).isNotNull();
        assertThat(contar("analitica.energia_mensual")).isEqualTo(720 * 12);

        Map<String, Map<String, Object>> calculado = new HashMap<>();
        jdbc.queryForList("SELECT *, extract(month FROM mes)::int AS m FROM analitica.balance_transformador "
                + "WHERE ejecucion_id = ?", id).forEach(f -> calculado.put(f.get("m") + "/" + f.get("transformador_id"), f));
        assertThat(calculado).hasSize(960);
        BigDecimal tol = new BigDecimal("0.01");
        try (Reader r = Files.newBufferedReader(DATA.resolve("balance_mensual_referencia.csv"));
             CSVParser p = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build().parse(r)) {
            for (CSVRecord ref : p) {
                String k = ref.get("mes") + "/" + ref.get("transformer_id");
                Map<String, Object> f = calculado.get(k);
                assertThat(((BigDecimal) f.get("energia_inyectada_kwh")).subtract(new BigDecimal(ref.get("energia_inyectada_kwh"))).abs())
                        .as(k).isLessThanOrEqualTo(tol);
                assertThat(((BigDecimal) f.get("energia_registrada_kwh")).subtract(new BigDecimal(ref.get("energia_registrada_medidores_kwh"))).abs())
                        .as(k).isLessThanOrEqualTo(tol);
                assertThat(((BigDecimal) f.get("porcentaje_perdidas")).subtract(new BigDecimal(ref.get("porcentaje_perdidas"))).abs())
                        .as(k).isLessThanOrEqualTo(tol);
                assertThat(f.get("clasificacion")).as(k).isEqualTo(ref.get("clasificacion_analitica"));
            }
        }
        assertThat(contar("analitica.balance_circuito")).isEqualTo(48);

        List<Map<String, Object>> criticos = jdbc.queryForList("SELECT * FROM analitica.critico WHERE ejecucion_id = ? "
                + "ORDER BY tipo_elemento DESC, elemento_id", id);
        assertThat(criticos.stream().filter(c -> c.get("tipo_elemento").equals("TRANSFORMADOR")).map(c -> c.get("elemento_id")))
                .containsExactly("T-102", "T-115", "T-205", "T-308", "T-412");
        assertThat(criticos.stream().filter(c -> c.get("tipo_elemento").equals("CIRCUITO")).map(c -> c.get("elemento_id")))
                .containsExactly("MT-01", "MT-02", "MT-03", "MT-04");
        assertThat(criticos.stream().filter(c -> c.get("tipo_elemento").equals("TRANSFORMADOR"))
                .mapToInt(c -> (Integer) c.get("meses_alto_riesgo")).sum()).isEqualTo(42);
        assertThat(criticos.stream().filter(c -> c.get("tipo_elemento").equals("CIRCUITO"))
                .mapToInt(c -> (Integer) c.get("meses_alto_riesgo")).sum()).isEqualTo(42);   // suma de los de sus críticos
        for (Map<String, Object> c : criticos) {     // primer_mes: primer mes de un par consecutivo en ALTO RIESGO
            if (c.get("tipo_elemento").equals("TRANSFORMADOR")) {
                assertThat(jdbc.queryForObject("SELECT count(*) FROM analitica.balance_transformador WHERE ejecucion_id = ? "
                        + "AND transformador_id = ? AND mes = ?::date + interval '1 month' AND clasificacion LIKE 'ALTO%'",
                        Long.class, id, c.get("elemento_id"), c.get("primer_mes").toString())).isEqualTo(1);
            }
        }
    }

    @Test
    void losResultadosSeExponenPorLaApi() throws Exception {
        UUID id = lanzarYEsperar();
        var analista = user("analista").roles("ANALISTA_PERDIDAS");
        JsonNode crit = json.readTree(mvc.perform(get("/api/v1/analisis/" + id + "/criticos").with(analista)).andReturn()
                .getResponse().getContentAsString());
        assertThat(crit.get("criticos")).hasSize(9);
        JsonNode bal = json.readTree(mvc.perform(get("/api/v1/analisis/" + id + "/balance").param("transformador", "T-101")
                .param("mes", "2025-01").with(analista)).andReturn().getResponse().getContentAsString());
        assertThat(bal.get("filas")).hasSize(1);
        JsonNode t101 = bal.get("filas").get(0);
        assertThat(t101.get("energia_inyectada_kwh").decimalValue()).isEqualByComparingTo("30582.36");
        assertThat(t101.get("porcentaje_perdidas").decimalValue()).isEqualByComparingTo("3.49");
        assertThat(t101.get("clasificacion").asText()).isEqualTo("NORMAL (Pérdidas técnicas operativas)");
        JsonNode circ = json.readTree(mvc.perform(get("/api/v1/analisis/" + id + "/balance").param("nivel", "circuito")
                .param("circuito", "MT-01").with(analista)).andReturn().getResponse().getContentAsString());
        assertThat(circ.get("filas")).hasSize(12);
        assertThat(mvc.perform(get("/api/v1/analisis/" + UUID.randomUUID()).with(analista)).andReturn().getResponse()
                .getStatus()).isEqualTo(404);
        assertThat(json.readTree(mvc.perform(get("/api/v1/analisis").with(analista)).andReturn().getResponse()
                .getContentAsString())).hasSize(1);
    }

    @Test
    void laVistaDeR7SeRenderizaParaElAnalista() throws Exception {
        var res = mvc.perform(get("/consola/r7").with(user("analista").roles("ANALISTA_PERDIDAS"))
                .accept(MediaType.TEXT_HTML)).andReturn().getResponse();
        assertThat(res.getStatus()).isEqualTo(200);
        assertThat(res.getContentAsString()).contains("Lanzar análisis anual").contains("/js/r7.js");
    }
}
