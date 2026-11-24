package co.edu.smartgrid.simulador;

import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.LoteDatagramas;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.comun.topologia.CargadorEventosCuadrillas;
import co.edu.smartgrid.simulador.transporte.Json;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** El JSON respeta docs/contrato-datagrama.md: camelCase, ISO-8601 UTC, decimales como números. */
class ContratoJsonTest {

    @Test
    void datagramaSerializaConLosCamposYFormatosDelContrato() throws Exception {
        Datagrama d = new Datagrama(UUID.fromString("3f6c1b0e-8a5d-4c53-9d3e-2b7f0c1a9e41"), "SM-0001", "T-101",
                Instant.parse("2025-01-01T00:00:00Z"), new BigDecimal("119.8"), new BigDecimal("0.420"),
                new BigDecimal("1523.417"), "NORMAL", Instant.parse("2025-01-01T00:00:00.120Z"));
        JsonNode n = Json.mapper().readTree(Json.mapper().writeValueAsString(d));
        assertThat(n.fieldNames()).toIterable().containsExactlyInAnyOrder("id", "medidorId", "transformadorId",
                "timestamp", "voltajeRms", "potenciaActivaKw", "energiaAcumuladaKwh", "codigoEvento", "emitidoEn");
        assertThat(n.get("id").asText()).isEqualTo("3f6c1b0e-8a5d-4c53-9d3e-2b7f0c1a9e41");
        assertThat(n.get("timestamp").asText()).isEqualTo("2025-01-01T00:00:00Z");
        assertThat(n.get("emitidoEn").asText()).isEqualTo("2025-01-01T00:00:00.120Z");
        assertThat(n.get("voltajeRms").isNumber()).isTrue();
        assertThat(n.get("energiaAcumuladaKwh").decimalValue()).isEqualByComparingTo("1523.417");
    }

    @Test
    void loteSerializaConLoteIdEmitidoEnYDatagramasYSeDeserializa() throws Exception {
        Datagrama d = new Datagrama(UUID.randomUUID(), "SM-0001", "T-101", Instant.parse("2025-01-01T00:00:00Z"),
                new BigDecimal("119.8"), new BigDecimal("0.420"), new BigDecimal("1523.417"), "NORMAL",
                Instant.parse("2025-01-01T00:00:00.120Z"));
        LoteDatagramas lote = new LoteDatagramas(UUID.randomUUID(), Instant.parse("2025-01-01T00:00:00.500Z"), List.of(d));
        String json = Json.mapper().writeValueAsString(lote);
        JsonNode n = Json.mapper().readTree(json);
        assertThat(n.fieldNames()).toIterable().containsExactlyInAnyOrder("loteId", "emitidoEn", "datagramas");
        assertThat(n.get("datagramas")).hasSize(1);
        assertThat(Json.mapper().readValue(json, LoteDatagramas.class)).usingRecursiveComparison().isEqualTo(lote);
    }

    @Test
    void reporteDeCampoLlevaElCodigoDelCatalogoSinTextoLibreNiPrioridad() throws Exception {
        var catalogo = CatalogoEventosCampo.porDefecto();
        List<ReporteCampo> csv = CargadorEventosCuadrillas.cargar(Datos.DATA.resolve("eventos_cuadrillas.csv"), catalogo);
        ReporteCampo r = csv.get(0);
        JsonNode n = Json.mapper().readTree(Json.mapper().writeValueAsString(r));
        assertThat(n.fieldNames()).toIterable().containsExactlyInAnyOrder("id", "cuadrillaId", "transformadorId",
                "medidorId", "tipoEventoCampo", "ocurridoEn", "emitidoEn", "referenciaExterna");
        assertThat(n.get("tipoEventoCampo").asText()).isEqualTo("FUSIBLE_PRIMARIO_FUNDIDO");
        assertThat(n.get("ocurridoEn").asText()).isEqualTo("2025-01-14T09:30:00Z");
        assertThat(n.get("referenciaExterna").asText()).isEqualTo("REP-2025-0104");
        assertThat(n.has("prioridad")).isFalse();
        assertThat(n.has("tipoEvento")).isFalse();
    }

    @Test
    void camposOpcionalesNulosSeOmiten() throws Exception {
        ReporteCampo r = new ReporteCampo(UUID.randomUUID(), "CUAD-01", "T-101", null, "ACEITE_DIELECTRICO_DEGRADADO",
                Instant.parse("2025-03-01T00:00:00Z"), Instant.parse("2025-03-01T00:00:01Z"), null);
        JsonNode n = Json.mapper().readTree(Json.mapper().writeValueAsString(r));
        assertThat(n.has("medidorId")).isFalse();
        assertThat(n.has("referenciaExterna")).isFalse();
    }
}
