package co.edu.smartgrid.monolito.recepcion.ice;

import co.edu.smartgrid.distribuida.ice.IceHelper;
import co.edu.smartgrid.monolito.recepcion.RecepcionService;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.ObjectAdapter;
import com.zeroc.Ice.Util;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Recepción por ZeroC Ice del monolito: un adapter con el servant {@code TelemetryIngestor}. El thread pool del adapter
 * es la línea base de concurrencia (ADR 0009): cada llamada se atiende completa, de forma síncrona, en un hilo del pool.
 *
 * <p>Configuración (variables de entorno): {@code SMARTGRID_ICE_ENDPOINTS} (por defecto {@code tcp -h 0.0.0.0 -p 10000}),
 * {@code SMARTGRID_ICE_POOL_SIZE} y {@code SMARTGRID_ICE_POOL_SIZE_MAX} ({@code Ice.ThreadPool.Server.Size/SizeMax}),
 * {@code SMARTGRID_ICE_HABILITADO} (false para no abrir el puerto).
 */
@Component
@ConditionalOnProperty(name = "smartgrid.ice.habilitado", havingValue = "true", matchIfMissing = true)
public class ServidorIce implements SmartLifecycle {

    private static final Logger LOG = LoggerFactory.getLogger(ServidorIce.class);

    private final RecepcionService recepcion;
    private final String endpoints;
    private final int tamanoPool;
    private final int tamanoPoolMax;
    private Communicator comunicador;
    private ObjectAdapter adapter;

    public ServidorIce(RecepcionService recepcion,
                       @Value("${smartgrid.ice.endpoints:tcp -h 0.0.0.0 -p 10000}") String endpoints,
                       @Value("${smartgrid.ice.pool-size:8}") int tamanoPool,
                       @Value("${smartgrid.ice.pool-size-max:32}") int tamanoPoolMax) {
        this.recepcion = recepcion;
        this.endpoints = endpoints;
        this.tamanoPool = tamanoPool;
        this.tamanoPoolMax = Math.max(tamanoPool, tamanoPoolMax);
    }

    @Override
    public void start() {
        comunicador = IceHelper.initialize(Map.of(
                "MonolitoAdapter.Endpoints", endpoints,
                "Ice.ThreadPool.Server.Size", String.valueOf(tamanoPool),
                "Ice.ThreadPool.Server.SizeMax", String.valueOf(tamanoPoolMax)));
        adapter = comunicador.createObjectAdapter("MonolitoAdapter");
        adapter.add(new TelemetryIngestorI(recepcion), Util.stringToIdentity("TelemetryIngestor"));
        adapter.activate();
        LOG.info("Recepción Ice del monolito en [{}] (thread pool {}..{})", endpoints, tamanoPool, tamanoPoolMax);
    }

    @Override
    public void stop() {
        if (comunicador != null) {
            comunicador.destroy();
            comunicador = null;
        }
    }

    @Override
    public boolean isRunning() {
        return comunicador != null;
    }

    /** Endpoint efectivo (útil con el puerto 0 en las pruebas), p. ej. {@code tcp -h 127.0.0.1 -p 41234}. */
    public String endpointEfectivo() {
        return adapter.getEndpoints()[0].toString();
    }
}
