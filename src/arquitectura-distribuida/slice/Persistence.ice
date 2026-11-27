#pragma once

module smartgrid {
module persistence {

    struct ReadingRecord {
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

    sequence<ReadingRecord> ReadingRecordSeq;
    sequence<string> UuidSeq;

    struct EventRecord {
        string eventId;
        string origin;            // DATAGRAMA o REPORTE_CAMPO
        string deviceId;
        string transformerId;
        string code;
        bool unknownCode;
        string category;
        string priority;
        string resultingState;
        string crewId;
        string externalRef;
        string occurredAt;
    };

    sequence<EventRecord> EventRecordSeq;

    struct ElementStateRecord {
        string elementType;       // DISPOSITIVO, TRANSFORMADOR, CIRCUITO
        string elementId;
        string state;
        string persistentState;
        string since;
    };

    sequence<ElementStateRecord> ElementStateRecordSeq;

    struct StateChangeRecord {
        string elementType;
        string elementId;
        string previousState;
        string newState;
        string causeId;
        string occurredAt;
    };

    sequence<StateChangeRecord> StateChangeRecordSeq;

    interface PersistenceService {
        UuidSeq insertNewReadings(string batchId, string receivedAt, ReadingRecordSeq readings);
        void insertEvents(EventRecordSeq events);
        bool insertEventIfNew(EventRecord event);
        void saveStates(ElementStateRecordSeq states);
        void recordStateChanges(StateChangeRecordSeq changes);
        ElementStateRecordSeq loadAllStates();
    };

};
};
