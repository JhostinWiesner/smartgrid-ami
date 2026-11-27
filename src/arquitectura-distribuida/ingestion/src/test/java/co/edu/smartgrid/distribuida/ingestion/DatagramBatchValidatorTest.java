package co.edu.smartgrid.distribuida.ingestion;

import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.comun.topologia.Topologia;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DatagramBatchValidatorTest {

    private static final Instant T0 = Instant.parse("2025-01-01T00:00:00Z");
    private static DatagramBatchValidator validator;

    @BeforeAll
    static void init() {
        String dataDir = System.getProperty("smartgrid.data-dir", "data");
        Topologia topologia = Topologia.cargar(Path.of(dataDir));
        validator = new DatagramBatchValidator(topologia, CatalogoEventosCampo.porDefecto());
    }

    @Test
    void aceptaDatagramaValidoYSintetico() {
        Datagrama valido = dg("SM-0001", "T-101", "NORMAL");
        Datagrama sintetico = dg("SYN-T-101-0001", "T-101", "LAST_GASP");
        Datagrama desconocido = dg("SM-0001", "T-101", "NO_EXISTE");

        assertThat(validator.validateDatagram(valido)).isEmpty();
        assertThat(validator.validateDatagram(sintetico)).isEmpty();
        // ADR 0008: un código de evento no configurado NO rechaza el datagrama
        assertThat(validator.validateDatagram(desconocido)).isEmpty();
    }

    @Test
    void rechazaDispositivoInexistenteOSinNormalizarODeOtroTransformador() {
        assertThat(validator.validateDatagram(dg("SM-9999", "T-101", "NORMAL"))).isPresent();
        assertThat(validator.validateDatagram(dg("MACRO-T101", "T-101", "NORMAL"))).isPresent();
        assertThat(validator.validateDatagram(dg("SM-0001", "T-102", "NORMAL"))).isPresent();
    }

    @Test
    void validaReporteDeCampoSegunCatalogoYTopologia() {
        ReporteCampo valido = new ReporteCampo(UUID.randomUUID(), "CUAD-03", "T-101", "SM-0002",
                "FUSIBLE_PRIMARIO_FUNDIDO", T0, T0.plusSeconds(1), null, null);
        ReporteCampo fueraCatalogo = new ReporteCampo(UUID.randomUUID(), "CUAD-03", "T-101", "SM-0002",
                "CODIGO_INVENTADO", T0, T0.plusSeconds(1), null, null);
        ReporteCampo medidorOtroTrafo = new ReporteCampo(UUID.randomUUID(), "CUAD-03", "T-102", "SM-0001",
                "FUSIBLE_PRIMARIO_FUNDIDO", T0, T0.plusSeconds(1), null, null);

        assertThat(validator.validateFieldReport(valido)).isEmpty();
        assertThat(validator.validateFieldReport(fueraCatalogo)).isPresent();
        assertThat(validator.validateFieldReport(medidorOtroTrafo)).isPresent();
    }

    private static Datagrama dg(String medidor, String trafo, String codigo) {
        return new Datagrama(UUID.randomUUID(), medidor, trafo, T0,
                new BigDecimal("120.0"), new BigDecimal("0.500"), new BigDecimal("10.0"),
                codigo, T0);
    }
}
