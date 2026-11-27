package co.edu.smartgrid.distribuida.processing;

import co.edu.smartgrid.distribuida.ice.IceHelper;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.ObjectAdapter;
import com.zeroc.Ice.Util;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Map;

/** Expone {@link StatePublisher} como servicio Ice dentro del proceso de TelemetryProcessing. */
@Component
public class ProcessingIceServer {

    private static final Logger LOG = LoggerFactory.getLogger(ProcessingIceServer.class);

    private final StatePublisher statePublisher;
    private final String endpoints;
    private Communicator communicator;
    private ObjectAdapter adapter;

    public ProcessingIceServer(StatePublisher statePublisher,
                               @Value("${smartgrid.processing.ice-endpoints:tcp -h 0.0.0.0 -p 10001}") String endpoints) {
        this.statePublisher = statePublisher;
        this.endpoints = endpoints;
    }

    @PostConstruct
    public void start() {
        communicator = IceHelper.initialize(Map.of("ProcessingAdapter.Endpoints", endpoints));
        adapter = communicator.createObjectAdapter("ProcessingAdapter");
        adapter.add(statePublisher, Util.stringToIdentity("StatePublisher"));
        adapter.activate();
        LOG.info("TelemetryProcessing Ice StatePublisher activo en [{}]", endpoints);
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
