#pragma once

module smartgrid {
module observer {

    struct ElementState {
        string elementType;   // DISPOSITIVO, TRANSFORMADOR, CIRCUITO
        string elementId;
        string state;         // NORMAL, ADVERTENCIA, CORTE, SOSPECHA_FRAUDE
        string since;         // ISO-8601 UTC (vacío si no aplica)
    };

    sequence<ElementState> ElementStateSeq;

    struct StateUpdate {
        string transformerId;
        string circuitId;
        ElementStateSeq changes;
    };

    interface MonitoringObserver {
        void notifyStateChange(StateUpdate update);
    };

    interface StatePublisher {
        ElementStateSeq subscribe(string observerId, MonitoringObserver* observer);
        void unsubscribe(string observerId);
    };

};
};
