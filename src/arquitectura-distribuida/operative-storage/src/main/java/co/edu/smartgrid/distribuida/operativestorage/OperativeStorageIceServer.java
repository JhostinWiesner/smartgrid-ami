package co.edu.smartgrid.distribuida.operativestorage;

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

@Component
public class OperativeStorageIceServer {

    private static final Logger LOG = LoggerFactory.getLogger(OperativeStorageIceServer.class);

    private final PersistenceServiceI persistenceService;
    private final String endpoints;
    private final String poolSize;
    private final String poolSizeMax;
    private Communicator communicator;
    private ObjectAdapter adapter;

    public OperativeStorageIceServer(
            PersistenceServiceI persistenceService,
            @Value("${smartgrid.operative-storage.ice-endpoints:tcp -h 0.0.0.0 -p 10003}") String endpoints,
            @Value("${smartgrid.operative-storage.ice-pool-size:8}") String poolSize,
            @Value("${smartgrid.operative-storage.ice-pool-size-max:32}") String poolSizeMax) {
        this.persistenceService = persistenceService;
        this.endpoints = endpoints;
        this.poolSize = poolSize;
        this.poolSizeMax = poolSizeMax;
    }

    @PostConstruct
    public void start() {
        // Sin el pool, Ice despacha con un solo hilo (Ice.ThreadPool.Server.Size=1) y todas las llamadas de todas las
        // instancias de Processing se serializan en él.
        communicator = IceHelper.initialize(Map.of(
                "OperativeStorageAdapter.Endpoints", endpoints,
                "Ice.ThreadPool.Server.Size", poolSize,
                "Ice.ThreadPool.Server.SizeMax", poolSizeMax));
        adapter = communicator.createObjectAdapter("OperativeStorageAdapter");
        adapter.add(persistenceService, Util.stringToIdentity("PersistenceService"));
        adapter.activate();
        LOG.info("OperativeStorage Ice PersistenceService activo en [{}] (thread pool {}..{})", endpoints, poolSize,
                poolSizeMax);
    }

    Communicator communicator() {
        return communicator;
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
