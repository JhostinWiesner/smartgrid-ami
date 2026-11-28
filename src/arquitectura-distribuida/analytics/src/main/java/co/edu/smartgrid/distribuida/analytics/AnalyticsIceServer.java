package co.edu.smartgrid.distribuida.analytics;

import co.edu.smartgrid.distribuida.ice.IceHelper;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.ObjectAdapter;
import com.zeroc.Ice.Util;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.Map;

/** Adapter Ice del nodo Analytics: {@code ReportsCoordinator} (workers) y {@code ReportsService} (COD). */
@Component
@Profile("!precarga")
public class AnalyticsIceServer {

    private static final Logger LOG = LoggerFactory.getLogger(AnalyticsIceServer.class);

    private final ReportsCoordinatorI coordinador;
    private final ReportsServiceI servicio;
    private final String endpoints;
    private Communicator communicator;
    private ObjectAdapter adapter;

    public AnalyticsIceServer(ReportsCoordinatorI coordinador, ReportsServiceI servicio,
                              @Value("${smartgrid.analytics.ice-endpoints:tcp -h 0.0.0.0 -p 10004}") String endpoints) {
        this.coordinador = coordinador;
        this.servicio = servicio;
        this.endpoints = endpoints;
    }

    @PostConstruct
    public void start() {
        communicator = IceHelper.initialize(Map.of("AnalyticsAdapter.Endpoints", endpoints));
        adapter = communicator.createObjectAdapter("AnalyticsAdapter");
        adapter.add(coordinador, Util.stringToIdentity("ReportsCoordinator"));
        adapter.add(servicio, Util.stringToIdentity("ReportsService"));
        adapter.activate();
        LOG.info("Analytics activo en [{}]: ReportsCoordinator y ReportsService", endpoints);
    }

    public String publishedEndpointString() {
        return adapter.getEndpoints()[0].toString();
    }

    @PreDestroy
    public void stop() {
        if (communicator != null) {
            communicator.destroy();
        }
    }
}
