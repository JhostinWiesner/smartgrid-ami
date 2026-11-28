#pragma once

// R7 distribuido (ADR 0019): ReportsCoordinator lo llaman los AnalyticsWorker; ReportsService lo llama la COD (ADR 0014).
// Los montos en kWh viajan como texto decimal (sin coma flotante, ADR 0006); un valor sin definir es la cadena vacía.

module smartgrid {
module analytics {

    sequence<string> StringSeq;

    // ---- Master-Worker ------------------------------------------------------------------------------------------

    // Una tarea es un mes completo del año (2025): month = 1..12. transformerIds vacío = todos los transformadores.
    struct AnalyticsTask {
        string taskId;
        string executionId;
        int month;
        StringSeq transformerIds;
    };

    // Suma mensual de potencia activa en vatios enteros de un dispositivo (ADR 0006).
    struct DeviceMonthSum {
        string deviceId;
        string transformerId;
        int month;
        long powerSumW;
        int readings;
    };

    sequence<DeviceMonthSum> DeviceMonthSumSeq;

    struct PartialResult {
        string taskId;
        string executionId;
        string workerId;
        DeviceMonthSumSeq sums;
        long rowsRead;
    };

    // hasTask = false: no hay tarea ahora; si analysisActive es true conviene volver a preguntar, si no, no hay análisis.
    struct TaskAssignment {
        bool hasTask;
        bool analysisActive;
        AnalyticsTask task;
    };

    exception InvalidResultException {
        string reason;
    };

    interface ReportsCoordinator {
        void registerWorker(string workerId);
        TaskAssignment nextTask(string workerId);
        void submitPartialResult(PartialResult result) throws InvalidResultException;
        void reportTaskFailure(string taskId, string executionId, string workerId, string reason);
    };

    // ---- Resultados hacia la COD --------------------------------------------------------------------------------

    struct ExecutionState {
        string executionId;
        string implementation;    // DISTRIBUIDO
        int workers;
        string state;             // EN_CURSO, COMPLETADA o FALLIDA
        string startedAt;         // ISO-8601 UTC
        string finishedAt;        // vacío mientras no termine
        long readings;            // -1 si todavía no se conoce
        string error;
    };

    sequence<ExecutionState> ExecutionStateSeq;

    struct TransformerBalanceRow {
        string transformerId;
        string circuitId;
        string month;             // YYYY-MM
        string injectedKwh;
        string registeredKwh;
        string lossesKwh;         // vacío si SIN_DATOS_MACROMEDIDOR
        string lossPercent;
        string classification;
        string quality;
    };

    sequence<TransformerBalanceRow> TransformerBalanceSeq;

    struct CircuitBalanceRow {
        string circuitId;
        string month;
        string injectedKwh;
        string registeredKwh;
        string lossesKwh;
        string lossPercent;
    };

    sequence<CircuitBalanceRow> CircuitBalanceSeq;

    struct CriticalRow {
        string elementType;       // TRANSFORMADOR o CIRCUITO
        string elementId;
        string firstMonth;        // YYYY-MM
        int highRiskMonths;
    };

    sequence<CriticalRow> CriticalSeq;

    exception AnalysisInProgressException {
        string reason;
    };

    exception ExecutionNotFoundException {
        string reason;
    };

    // Filtros opcionales: cadena vacía = sin filtro.
    interface ReportsService {
        string startAnalysis() throws AnalysisInProgressException;
        ExecutionState getExecution(string executionId) throws ExecutionNotFoundException;
        ExecutionStateSeq listExecutions();
        TransformerBalanceSeq getTransformerBalance(string executionId, string circuitId, string transformerId,
                                                     string month) throws ExecutionNotFoundException;
        CircuitBalanceSeq getCircuitBalance(string executionId, string circuitId, string month)
                throws ExecutionNotFoundException;
        CriticalSeq getCriticals(string executionId) throws ExecutionNotFoundException;
    };

};
};
