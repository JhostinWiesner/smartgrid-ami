package co.edu.smartgrid.distribuida.cod;

import com.zeroc.Ice.Current;
import org.springframework.stereotype.Component;
import smartgrid.observer.MonitoringObserver;
import smartgrid.observer.StateUpdate;

/** Servant Ice {@link MonitoringObserver}: recibe callbacks de {@code StatePublisher} y los propaga a SSE. */
@Component
public class MonitoringObserverI implements MonitoringObserver {

    private final CodNetworkState state;
    private final SseEmitterManager sseManager;

    public MonitoringObserverI(CodNetworkState state, SseEmitterManager sseManager) {
        this.state = state;
        this.sseManager = sseManager;
    }

    @Override
    public void notifyStateChange(StateUpdate update, Current current) {
        // una notificación repetida o más vieja (otra instancia de TelemetryProcessing tras un rebalanceo) no cambia nada
        if (state.applyUpdate(update)) {
            sseManager.notifyCircuitChanged(update.circuitId);
        }
    }
}
