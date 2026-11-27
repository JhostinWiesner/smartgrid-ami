package co.edu.smartgrid.distribuida.ingestion;

import com.zeroc.Ice.Current;
import smartgrid.telemetry.BatchResponse;
import smartgrid.telemetry.DatagramBatchDto;
import smartgrid.telemetry.FieldReportDto;
import smartgrid.telemetry.FieldReportResponse;
import smartgrid.telemetry.InvalidRequestException;
import smartgrid.telemetry.ServiceUnavailableException;
import smartgrid.telemetry.TelemetryIngestor;

import java.time.Instant;

/** Servant ZeroC Ice del nodo Ingestion: delega en {@link IngestionProxy}. */
public class TelemetryIngestorI implements TelemetryIngestor {

    private final IngestionProxy proxy;

    public TelemetryIngestorI(IngestionProxy proxy) {
        this.proxy = proxy;
    }

    @Override
    public BatchResponse submitDatagramBatch(DatagramBatchDto batch, Current current)
            throws InvalidRequestException, ServiceUnavailableException {
        return proxy.ingestBatch(batch, Instant.now());
    }

    @Override
    public FieldReportResponse submitFieldReport(FieldReportDto report, Current current)
            throws InvalidRequestException, ServiceUnavailableException {
        return proxy.ingestFieldReport(report, Instant.now());
    }
}
