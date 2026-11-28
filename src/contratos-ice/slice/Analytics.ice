#pragma once

module smartgrid {
module analytics {

    struct AnalyticsTask {
        string taskId;
        string executionId;
        string partitionKey;
        string partitionValue;
    };

    struct PartialResult {
        string taskId;
        string executionId;
        string workerId;
        string payload;
    };

    interface ReportsCoordinator {
        AnalyticsTask getTask(string workerId);
        void subscribeWorker(string workerId);
        void addPartialResult(PartialResult result);
    };

    interface AnalyticsWorkerCallback {
        void notify(string message);
    };

};
};
