package co.edu.smartgrid.distribuida.cod;

import co.edu.smartgrid.distribuida.ice.IceHelper;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.ObjectAdapter;
import com.zeroc.Ice.Util;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import smartgrid.observer.ElementState;
import smartgrid.observer.MonitoringObserverPrx;
import smartgrid.observer.StatePublisherPrx;

import java.util.Map;

/**
 * Cliente/adaptador Ice del nodo COD: expone {@link MonitoringObserverI} y se suscribe (con reintento automático)
 * al {@code StatePublisher} de {@code TelemetryProcessing}.
 */
@Component
public class CodIceClient {

    private static final Logger LOG = LoggerFactory.getLogger(CodIceClient.class);

    private final MonitoringObserverI observerServant;
    private final CodNetworkState networkState;
    private final String observerId;
    private final String iceEndpoints;
    private final String statePublisherProxy;

    private Communicator communicator;
    private ObjectAdapter adapter;
    private MonitoringObserverPrx observerPrx;
    private volatile boolean subscribed = false;

    public CodIceClient(MonitoringObserverI observerServant,
                        CodNetworkState networkState,
                        @Value("${smartgrid.cod.observer-id:cod-1}") String observerId,
                        @Value("${smartgrid.cod.ice-endpoints:tcp -h 0.0.0.0 -p 10002}") String iceEndpoints,
                        @Value("${smartgrid.cod.state-publisher-proxy:StatePublisher:tcp -h localhost -p 10001}")
                        String statePublisherProxy) {
        this.observerServant = observerServant;
        this.networkState = networkState;
        this.observerId = observerId;
        this.iceEndpoints = iceEndpoints;
        this.statePublisherProxy = statePublisherProxy;
    }

    @PostConstruct
    public void start() {
        communicator = IceHelper.initialize(Map.of("CodObserverAdapter.Endpoints", iceEndpoints));
        adapter = communicator.createObjectAdapter("CodObserverAdapter");
        observerPrx = MonitoringObserverPrx.uncheckedCast(
                adapter.add(observerServant, Util.stringToIdentity("MonitoringObserver-" + observerId)));
        adapter.activate();
        trySubscribe();
    }

    @Scheduled(fixedDelayString = "${smartgrid.cod.subscribe-retry-ms:5000}")
    public void ensureSubscribed() {
        if (!subscribed) {
            trySubscribe();
        }
    }

    public synchronized boolean trySubscribe() {
        if (communicator == null || statePublisherProxy == null || statePublisherProxy.isBlank()) {
            return false;
        }
        try {
            StatePublisherPrx pub = StatePublisherPrx.checkedCast(communicator.stringToProxy(statePublisherProxy));
            if (pub != null) {
                ElementState[] snapshot = pub.subscribe(observerId, observerPrx);
                networkState.applySnapshot(snapshot);
                subscribed = true;
                LOG.info("COD [{}] suscrito a StatePublisher [{}] (snapshot={} elementos)",
                        observerId, statePublisherProxy, snapshot != null ? snapshot.length : 0);
                return true;
            }
        } catch (Exception e) {
            subscribed = false;
            LOG.debug("StatePublisher aún no disponible en [{}]: {}", statePublisherProxy, e.getMessage());
        }
        return false;
    }

    public String publishedEndpointString() {
        return adapter.getEndpoints()[0].toString();
    }

    @PreDestroy
    public void stop() {
        try {
            if (subscribed && communicator != null) {
                StatePublisherPrx pub = StatePublisherPrx.checkedCast(communicator.stringToProxy(statePublisherProxy));
                if (pub != null) {
                    pub.unsubscribe(observerId);
                }
            }
        } catch (Exception ignored) { }
        if (communicator != null) {
            communicator.destroy();
        }
    }
}
