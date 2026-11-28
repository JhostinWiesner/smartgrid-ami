package co.edu.smartgrid.distribuida.worker;

import co.edu.smartgrid.distribuida.ice.IceHelper;
import com.zeroc.Ice.Communicator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import smartgrid.analytics.ReportsCoordinatorPrx;

import java.lang.management.ManagementFactory;
import java.util.Map;

/**
 * Nodo Worker (AnalyticsWorker): Java puro + Ice + JDBC. Variables: {@code SMARTGRID_ANALYTICS_PROXY},
 * {@code SMARTGRID_DW_URL}, {@code SMARTGRID_DW_USER}, {@code SMARTGRID_DW_PASSWORD}, {@code SMARTGRID_WORKER_ID},
 * {@code SMARTGRID_WORKER_ESPERA_MS} y {@code SMARTGRID_WORKER_FETCH_SIZE}.
 */
public final class WorkerApp {

    private static final Logger LOG = LoggerFactory.getLogger(WorkerApp.class);

    private WorkerApp() { }

    public static void main(String[] args) throws Exception {
        String proxy = env("SMARTGRID_ANALYTICS_PROXY", "ReportsCoordinator:tcp -h localhost -p 10004");
        String url = env("SMARTGRID_DW_URL", "jdbc:postgresql://localhost:5435/smartgrid");
        String usuario = env("SMARTGRID_DW_USER", "smartgrid");
        String clave = env("SMARTGRID_DW_PASSWORD", "smartgrid");
        String id = env("SMARTGRID_WORKER_ID", "worker-" + ManagementFactory.getRuntimeMXBean().getName());
        long esperaMs = Long.parseLong(env("SMARTGRID_WORKER_ESPERA_MS", "1000"));
        int fetchSize = Integer.parseInt(env("SMARTGRID_WORKER_FETCH_SIZE", "10000"));

        try (Communicator communicator = IceHelper.initialize(Map.of())) {
            ReportsCoordinatorPrx prx = ReportsCoordinatorPrx.uncheckedCast(communicator.stringToProxy(proxy));
            Worker worker = new Worker(id, new CoordinadorIce(prx), new LectorJdbc(url, usuario, clave, fetchSize), esperaMs);
            Runtime.getRuntime().addShutdownHook(new Thread(worker::detener, "worker-shutdown"));
            LOG.info("Nodo Worker [{}] -> coordinador [{}], DW [{}]", id, proxy, url);
            worker.run();
        }
    }

    private static String env(String nombre, String defecto) {
        String v = System.getenv(nombre);
        return v == null || v.isBlank() ? defecto : v;
    }
}
