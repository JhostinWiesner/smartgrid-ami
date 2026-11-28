package co.edu.smartgrid.distribuida.processing;

import co.edu.smartgrid.comun.modelo.Circuito;
import co.edu.smartgrid.comun.modelo.Transformador;
import co.edu.smartgrid.comun.topologia.Topologia;
import com.zeroc.Ice.Current;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import smartgrid.observer.ElementState;
import smartgrid.observer.MonitoringObserverPrx;
import smartgrid.observer.StateUpdate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * StatePublisher (patrón Observer): mantiene las suscripciones remotas de {@link MonitoringObserverPrx} y
 * publica cambios de estado de forma asíncrona (AMI de Ice) con un pool acotado para no bloquear el Pipeline.
 */
@Component
public class StatePublisher implements smartgrid.observer.StatePublisher {

    private static final Logger LOG = LoggerFactory.getLogger(StatePublisher.class);

    private final NetworkStateCache cache;
    private final Topologia topologia;
    private final Map<String, MonitoringObserverPrx> observers = new ConcurrentHashMap<>();
    private final ExecutorService executor = new ThreadPoolExecutor(
            2, 8, 60L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1024),
            r -> {
                Thread t = new Thread(r, "state-publisher");
                t.setDaemon(true);
                return t;
            },
            new ThreadPoolExecutor.DiscardOldestPolicy());

    public StatePublisher(NetworkStateCache cache, Topologia topologia) {
        this.cache = cache;
        this.topologia = topologia;
    }

    @Override
    public ElementState[] subscribe(String observerId, MonitoringObserverPrx observer, Current current) {
        if (observerId != null && !observerId.isBlank() && observer != null) {
            observers.put(observerId, observer);
            LOG.info("Observer suscrito: {} (total={})", observerId, observers.size());
        }
        return currentSnapshot();
    }

    @Override
    public void unsubscribe(String observerId, Current current) {
        if (observerId != null) {
            observers.remove(observerId);
            LOG.info("Observer desuscrito: {} (total={})", observerId, observers.size());
        }
    }

    public void notifyStateChanges(StateUpdate update) {
        if (update == null || update.changes == null || update.changes.length == 0 || observers.isEmpty()) {
            return;
        }
        for (var entry : observers.entrySet()) {
            String observerId = entry.getKey();
            MonitoringObserverPrx prx = entry.getValue();
            executor.submit(() -> {
                try {
                    prx.notifyStateChangeAsync(update).whenComplete((ignored, ex) -> {
                        if (ex != null) {
                            LOG.warn("Error notificando observer {}, se elimina suscripción: {}",
                                    observerId, ex.getMessage());
                            observers.remove(observerId, prx);
                        }
                    });
                } catch (Exception e) {
                    LOG.warn("Fallo invocando observer {}, se elimina suscripción: {}",
                            observerId, e.getMessage());
                    observers.remove(observerId, prx);
                }
            });
        }
    }

    public int observerCount() {
        return observers.size();
    }

    private ElementState[] currentSnapshot() {
        List<ElementState> list = new ArrayList<>();
        for (Transformador t : topologia.transformadores()) {
            NetworkStateCache.Elemento e = cache.transformador(t.id());
            if (e.desde() != null || !"NORMAL".equals(e.estado().name())) {
                list.add(new ElementState(NetworkStateCache.TRANSFORMADOR, t.id(), e.estado().name(),
                        e.desde() != null ? e.desde().toString() : "", "", "", ""));
            }
        }
        for (Circuito c : topologia.circuitos()) {
            NetworkStateCache.Elemento e = cache.circuito(c.id());
            if (e.desde() != null || !"NORMAL".equals(e.estado().name())) {
                list.add(new ElementState(NetworkStateCache.CIRCUITO, c.id(), e.estado().name(),
                        e.desde() != null ? e.desde().toString() : "", "", "", ""));
            }
        }
        return list.toArray(new ElementState[0]);
    }
}
