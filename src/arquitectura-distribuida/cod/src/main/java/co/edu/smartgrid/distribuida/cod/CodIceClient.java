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

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cliente/adaptador Ice del nodo COD: expone {@link MonitoringObserverI} y se suscribe a <b>todas</b> las instancias de
 * {@code TelemetryProcessing} (lista de proxies de {@code StatePublisher}), porque cada instancia solo notifica los
 * cambios de las particiones que consume.
 *
 * <p>Con varias máquinas, {@code SMARTGRID_COD_ICE_PUBLISHED_ENDPOINTS} (p. ej. {@code tcp -h <ip del COD> -p 10002}) fija el
 * endpoint que llevan los proxies del observer; sin él Ice publica las interfaces locales.
 *
 * <p>Cada {@code smartgrid.cod.subscribe-retry-ms} el COD vuelve a suscribirse a cada instancia: si una no respondía se
 * registra apenas vuelve, y si se reinició (y perdió la suscripción sin que el COD lo notara) queda registrada de nuevo.
 * {@code subscribe} es idempotente por {@code observerId} y devuelve el estado completo, que el COD aplica con la regla
 * de «solo lo más nuevo» ({@link CodNetworkState}); así, al reconectar, recupera lo que pudo perder.
 */
@Component
public class CodIceClient {

    private static final Logger LOG = LoggerFactory.getLogger(CodIceClient.class);

    private final MonitoringObserverI observerServant;
    private final CodNetworkState networkState;
    private final String observerId;
    private final String iceEndpoints;
    private final String publishedEndpoints;
    private final List<String> statePublisherProxies;
    /** Estado de la suscripción por proxy (solo para registrar en el log las transiciones). */
    private final Map<String, Boolean> suscrito = new ConcurrentHashMap<>();

    private Communicator communicator;
    private ObjectAdapter adapter;
    private MonitoringObserverPrx observerPrx;

    public CodIceClient(MonitoringObserverI observerServant,
                        CodNetworkState networkState,
                        @Value("${smartgrid.cod.observer-id:cod-1}") String observerId,
                        @Value("${smartgrid.cod.ice-endpoints:tcp -h 0.0.0.0 -p 10002}") String iceEndpoints,
                        @Value("${smartgrid.cod.ice-published-endpoints:}") String publishedEndpoints,
                        @Value("${smartgrid.cod.state-publisher-proxies:StatePublisher:tcp -h localhost -p 10001}")
                        String statePublisherProxies) {
        this.observerServant = observerServant;
        this.networkState = networkState;
        this.observerId = observerId;
        this.iceEndpoints = iceEndpoints;
        this.publishedEndpoints = publishedEndpoints == null ? "" : publishedEndpoints.trim();
        this.statePublisherProxies = parsear(statePublisherProxies);
    }

    /** Separa por comas (los proxies de Ice no llevan comas). */
    static List<String> parsear(String lista) {
        if (lista == null) {
            return List.of();
        }
        return Arrays.stream(lista.split(",")).map(String::trim).filter(s -> !s.isEmpty()).distinct().toList();
    }

    @PostConstruct
    public void start() {
        Map<String, String> props = new HashMap<>(Map.of(
                "CodObserverAdapter.Endpoints", iceEndpoints,
                // una instancia caída no debe colgar el ciclo de suscripción
                "Ice.Override.ConnectTimeout", "2000",
                "Ice.Default.InvocationTimeout", "5000"));
        if (!publishedEndpoints.isEmpty()) {
            // con varias máquinas, el proxy del observer que recibe TelemetryProcessing debe llevar la IP real del COD
            props.put("CodObserverAdapter.PublishedEndpoints", publishedEndpoints);
        }
        communicator = IceHelper.initialize(props);
        adapter = communicator.createObjectAdapter("CodObserverAdapter");
        observerPrx = MonitoringObserverPrx.uncheckedCast(
                adapter.add(observerServant, Util.stringToIdentity("MonitoringObserver-" + observerId)));
        adapter.activate();
        ensureSubscribed();
    }

    /** Se suscribe (o renueva la suscripción) a cada instancia; las que no responden se reintentan en el siguiente ciclo. */
    @Scheduled(fixedDelayString = "${smartgrid.cod.subscribe-retry-ms:5000}")
    public synchronized void ensureSubscribed() {
        for (String proxy : statePublisherProxies) {
            trySubscribe(proxy);
        }
    }

    public synchronized boolean trySubscribe(String statePublisherProxy) {
        if (communicator == null || statePublisherProxy == null || statePublisherProxy.isBlank()) {
            return false;
        }
        try {
            StatePublisherPrx pub = StatePublisherPrx.checkedCast(communicator.stringToProxy(statePublisherProxy));
            if (pub != null) {
                ElementState[] snapshot = pub.subscribe(observerId, observerPrx);
                int aplicados = networkState.applySnapshot(snapshot);
                if (!Boolean.TRUE.equals(suscrito.put(statePublisherProxy, true))) {
                    LOG.info("COD [{}] suscrito a StatePublisher [{}] (snapshot={} elementos, {} aplicados)",
                            observerId, statePublisherProxy, snapshot != null ? snapshot.length : 0, aplicados);
                }
                return true;
            }
        } catch (Exception e) {
            if (!Boolean.FALSE.equals(suscrito.put(statePublisherProxy, false))) {
                LOG.warn("StatePublisher [{}] no responde; se reintenta cada ciclo: {}", statePublisherProxy,
                        e.getMessage());
            }
        }
        return false;
    }

    /** Proxies a los que se intenta suscribir. */
    public List<String> statePublisherProxies() {
        return statePublisherProxies;
    }

    /** Cantidad de instancias a las que el COD está suscrito en este momento (según el último ciclo). */
    public long instanciasSuscritas() {
        return suscrito.values().stream().filter(Boolean::booleanValue).count();
    }

    public String publishedEndpointString() {
        return adapter.getEndpoints()[0].toString();
    }

    @PreDestroy
    public void stop() {
        if (communicator != null) {
            for (String proxy : statePublisherProxies) {
                if (Boolean.TRUE.equals(suscrito.get(proxy))) {
                    try {
                        StatePublisherPrx pub = StatePublisherPrx.checkedCast(communicator.stringToProxy(proxy));
                        if (pub != null) {
                            pub.unsubscribe(observerId);
                        }
                    } catch (Exception ignored) { }
                }
            }
            communicator.destroy();
        }
    }
}
