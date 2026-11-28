package co.edu.smartgrid.monolito;

import co.edu.smartgrid.monolito.recepcion.RecepcionService;
import co.edu.smartgrid.monolito.recepcion.SolicitudInvalida;
import co.edu.smartgrid.monolito.recepcion.ice.TelemetryIngestorI;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessException;
import smartgrid.telemetry.DatagramBatchDto;
import smartgrid.telemetry.DatagramDto;
import smartgrid.telemetry.FieldReportDto;
import smartgrid.telemetry.InvalidRequestException;
import smartgrid.telemetry.ServiceUnavailableException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Correspondencia de errores del servant Ice del monolito (sin base de datos): permanente frente a reintento. */
class TelemetryIngestorIceTest {

    private static DatagramDto dto(String id) {
        return new DatagramDto(id, "SM-0001", "T-101", "2025-01-01T00:00:00Z", 120, 0.5, 10, "NORMAL",
                "2025-01-01T00:00:00Z");
    }

    @Test
    void laBaseCaidaOElPoolAgotadoResponden_ServiceUnavailable() {
        RecepcionService recepcion = mock(RecepcionService.class);
        when(recepcion.recibirDatagramas(any(), any(), any(), any()))
                .thenThrow(new DataAccessResourceFailureException("pool agotado"));
        when(recepcion.recibirReporte(any(co.edu.smartgrid.comun.modelo.ReporteCampo.class)))
                .thenThrow(new TransientDataAccessException("transitorio") { });
        TelemetryIngestorI servant = new TelemetryIngestorI(recepcion);

        DatagramBatchDto lote = new DatagramBatchDto(UUID.randomUUID().toString(), "2025-01-01T00:00:00Z",
                new DatagramDto[] {dto(UUID.randomUUID().toString())});
        assertThatThrownBy(() -> servant.submitDatagramBatch(lote, null)).isInstanceOf(ServiceUnavailableException.class);

        FieldReportDto reporte = new FieldReportDto(UUID.randomUUID().toString(), "CUAD-01", "T-101", "",
                "FUSIBLE_PRIMARIO_FUNDIDO", "2025-01-01T00:00:00Z", "2025-01-01T00:00:00Z", "", "");
        assertThatThrownBy(() -> servant.submitFieldReport(reporte, null)).isInstanceOf(ServiceUnavailableException.class);
    }

    @Test
    void lasSolicitudesInvalidasSonRechazoPermanente() {
        RecepcionService recepcion = mock(RecepcionService.class);
        when(recepcion.recibirDatagramas(any(), any(), any(), any())).thenThrow(new SolicitudInvalida("demasiado grande"));
        TelemetryIngestorI servant = new TelemetryIngestorI(recepcion);

        assertThatThrownBy(() -> servant.submitDatagramBatch(null, null)).isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> servant.submitDatagramBatch(
                new DatagramBatchDto("no-es-uuid", "2025-01-01T00:00:00Z", new DatagramDto[] {dto("x")}), null))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> servant.submitDatagramBatch(
                new DatagramBatchDto(UUID.randomUUID().toString(), "2025-01-01T00:00:00Z", new DatagramDto[0]), null))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> servant.submitDatagramBatch(
                new DatagramBatchDto(UUID.randomUUID().toString(), "2025-01-01T00:00:00Z",
                        new DatagramDto[] {dto(UUID.randomUUID().toString())}), null))
                .isInstanceOfSatisfying(InvalidRequestException.class, e -> assertThat(e.message).contains("demasiado grande"));
    }

    @Test
    void unDatagramaMalFormadoSeRechazaSinImpedirLosDemas() throws Exception {
        RecepcionService recepcion = mock(RecepcionService.class);
        when(recepcion.recibirDatagramas(any(), any(), any(), any())).thenAnswer(inv -> {
            java.util.List<?> malformados = inv.getArgument(2);
            assertThat(malformados).hasSize(1);
            return new co.edu.smartgrid.comun.modelo.RespuestaLote(inv.getArgument(0), java.util.List.of(), java.util.List.of(),
                    inv.<java.util.List<co.edu.smartgrid.comun.modelo.RespuestaLote.Rechazo>>getArgument(2));
        });
        TelemetryIngestorI servant = new TelemetryIngestorI(recepcion);
        DatagramDto malo = new DatagramDto(UUID.randomUUID().toString(), "SM-0001", "T-101", "no-es-fecha", 120, 0.5, 10,
                "NORMAL", "2025-01-01T00:00:00Z");
        var resp = servant.submitDatagramBatch(new DatagramBatchDto(UUID.randomUUID().toString(), "2025-01-01T00:00:00Z",
                new DatagramDto[] {malo}), null);
        assertThat(resp.results).hasSize(1);
        assertThat(resp.results[0].status).isEqualTo("REJECTED");
    }
}
