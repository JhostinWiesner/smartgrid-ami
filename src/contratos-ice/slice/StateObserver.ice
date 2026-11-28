#pragma once

module smartgrid {
module observer {

    struct ElementState {
        string elementType;   // DISPOSITIVO, TRANSFORMADOR, CIRCUITO
        string elementId;
        string state;         // NORMAL, ADVERTENCIA, CORTE, SOSPECHA_FRAUDE
        string since;         // ISO-8601 UTC (vacío si no aplica)
        // Causa del cambio (vacías en el snapshot): sirve para ordenar notificaciones repetidas tras un rebalanceo
        // (por `since`, con el desempate del ADR 0008) y para medir la latencia de notificación (E3).
        string causeId;          // id del datagrama o del reporte de campo que causó el cambio
        string causeKind;        // DATAGRAM o FIELD_REPORT
        string causeEmittedAt;   // emitidoEn de la causa, ISO-8601 UTC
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
