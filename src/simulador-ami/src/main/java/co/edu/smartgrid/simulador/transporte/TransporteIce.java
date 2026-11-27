package co.edu.smartgrid.simulador.transporte;

import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.LoteDatagramas;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.comun.modelo.RespuestaLote;
import co.edu.smartgrid.comun.modelo.RespuestaReporte;
import co.edu.smartgrid.distribuida.ice.IceHelper;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.LocalException;
import smartgrid.telemetry.BatchResponse;
import smartgrid.telemetry.DatagramBatchDto;
import smartgrid.telemetry.DatagramDto;
import smartgrid.telemetry.DatagramResult;
import smartgrid.telemetry.FieldReportDto;
import smartgrid.telemetry.FieldReportResponse;
import smartgrid.telemetry.InvalidRequestException;
import smartgrid.telemetry.ServiceUnavailableException;
import smartgrid.telemetry.TelemetryIngestorPrx;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Transporte ZeroC Ice hacia el nodo {@code Ingestion} ({@code TelemetryIngestor}).
 * Traduce fallos transitorios ({@link ServiceUnavailableException}, {@link LocalException}) a {@link IOException}
 * para que el {@code Outbox} reintente, y {@link InvalidRequestException} a {@link TransporteException} permanente.
 */
public final class TransporteIce implements Transporte {

    private final Communicator communicator;
    private final String proxyString;
    private volatile TelemetryIngestorPrx cachedProxy;

    public TransporteIce(String proxyString) {
        this.proxyString = proxyString;
        this.communicator = IceHelper.initialize(Map.of(
                "Ice.Default.InvocationTimeout", "10000"
        ));
    }

    @Override
    public RespuestaLote enviarLote(LoteDatagramas lote) throws IOException {
        DatagramDto[] dtos = new DatagramDto[lote.datagramas().size()];
        for (int i = 0; i < lote.datagramas().size(); i++) {
            Datagrama d = lote.datagramas().get(i);
            dtos[i] = new DatagramDto(
                    d.id().toString(),
                    d.medidorId(),
                    d.transformadorId(),
                    d.timestamp().toString(),
                    d.voltajeRms().doubleValue(),
                    d.potenciaActivaKw().doubleValue(),
                    d.energiaAcumuladaKwh().doubleValue(),
                    d.codigoEvento(),
                    d.emitidoEn().toString()
            );
        }
        DatagramBatchDto batchDto = new DatagramBatchDto(
                lote.loteId().toString(),
                lote.emitidoEn().toString(),
                dtos
        );
        try {
            BatchResponse resp = proxy().submitDatagramBatch(batchDto);
            return mapBatchResponse(resp);
        } catch (InvalidRequestException e) {
            throw new TransporteException("Rechazo permanente Ice: " + e.message, true);
        } catch (ServiceUnavailableException e) {
            throw new IOException("Ingestion no disponible temporalmente: " + e.message, e);
        } catch (LocalException e) {
            cachedProxy = null;
            throw new IOException("Error de comunicación Ice: " + e.ice_id(), e);
        }
    }

    @Override
    public RespuestaReporte enviarReporte(ReporteCampo r) throws IOException {
        FieldReportDto dto = new FieldReportDto(
                r.id().toString(),
                r.cuadrillaId(),
                r.transformadorId(),
                r.medidorId() != null ? r.medidorId() : "",
                r.tipoEventoCampo(),
                r.ocurridoEn().toString(),
                r.emitidoEn().toString(),
                r.referenciaExterna() != null ? r.referenciaExterna() : "",
                r.fechaOriginal() != null ? r.fechaOriginal().toString() : ""
        );
        try {
            FieldReportResponse resp = proxy().submitFieldReport(dto);
            String resultado = switch (resp.result) {
                case "ACCEPTED" -> "ACEPTADO";
                case "DUPLICATE" -> "DUPLICADO";
                default -> "RECHAZADO";
            };
            String motivo = (resp.reason == null || resp.reason.isBlank()) ? null : resp.reason;
            return new RespuestaReporte(parseUuid(resp.id), resultado, motivo);
        } catch (InvalidRequestException e) {
            throw new TransporteException("Rechazo permanente Ice: " + e.message, true);
        } catch (ServiceUnavailableException e) {
            throw new IOException("Ingestion no disponible temporalmente: " + e.message, e);
        } catch (LocalException e) {
            cachedProxy = null;
            throw new IOException("Error de comunicación Ice: " + e.ice_id(), e);
        }
    }

    private TelemetryIngestorPrx proxy() throws IOException {
        TelemetryIngestorPrx p = cachedProxy;
        if (p != null) {
            return p;
        }
        try {
            p = TelemetryIngestorPrx.checkedCast(communicator.stringToProxy(proxyString));
            if (p == null) {
                throw new IOException("Proxy Ice nulo para " + proxyString);
            }
            cachedProxy = p;
            return p;
        } catch (LocalException e) {
            throw new IOException("No se pudo conectar al proxy Ice " + proxyString, e);
        }
    }

    private static RespuestaLote mapBatchResponse(BatchResponse resp) {
        List<UUID> aceptados = new ArrayList<>();
        List<UUID> duplicados = new ArrayList<>();
        List<RespuestaLote.Rechazo> rechazados = new ArrayList<>();
        for (DatagramResult r : resp.results) {
            UUID id = parseUuid(r.id);
            switch (r.status) {
                case "ACCEPTED" -> aceptados.add(id);
                case "DUPLICATE" -> duplicados.add(id);
                default -> rechazados.add(new RespuestaLote.Rechazo(id, r.reason));
            }
        }
        return new RespuestaLote(parseUuid(resp.batchId), aceptados, duplicados, rechazados);
    }

    private static UUID parseUuid(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        return UUID.fromString(s);
    }

    @Override
    public void close() {
        communicator.destroy();
    }
}
