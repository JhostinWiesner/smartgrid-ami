#pragma once

module smartgrid {
module telemetry {

    struct DatagramDto {
        string id;
        string meterId;
        string transformerId;
        string timestamp;
        double voltageRms;
        double activePowerKw;
        double accumulatedEnergyKwh;
        string eventCode;
        string emittedAt;
    };

    sequence<DatagramDto> DatagramSeq;

    struct DatagramBatchDto {
        string batchId;
        string emittedAt;
        DatagramSeq datagrams;
    };

    struct DatagramResult {
        string id;
        string status;   // ACCEPTED, DUPLICATE, REJECTED
        string reason;
    };

    sequence<DatagramResult> DatagramResultSeq;

    struct BatchResponse {
        string batchId;
        DatagramResultSeq results;
    };

    struct FieldReportDto {
        string id;
        string crewId;
        string transformerId;
        string meterId;
        string fieldEventType;
        string occurredAt;
        string emittedAt;
        string externalRef;
        string originalDate;
    };

    struct FieldReportResponse {
        string id;
        string result;   // ACCEPTED, DUPLICATE, REJECTED
        string reason;
    };

    exception InvalidRequestException {
        string message;
    };

    exception ServiceUnavailableException {
        string message;
    };

    interface TelemetryIngestor {
        BatchResponse submitDatagramBatch(DatagramBatchDto batch)
            throws InvalidRequestException, ServiceUnavailableException;

        FieldReportResponse submitFieldReport(FieldReportDto report)
            throws InvalidRequestException, ServiceUnavailableException;
    };

};
};
