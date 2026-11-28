package co.edu.smartgrid.distribuida.cod.r7;

import co.edu.smartgrid.distribuida.ice.IceHelper;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.LocalException;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import smartgrid.analytics.AnalysisInProgressException;
import smartgrid.analytics.CircuitBalanceRow;
import smartgrid.analytics.CriticalRow;
import smartgrid.analytics.ExecutionNotFoundException;
import smartgrid.analytics.ExecutionState;
import smartgrid.analytics.ReportsServicePrx;
import smartgrid.analytics.TransformerBalanceRow;

import java.util.List;
import java.util.Map;

/**
 * Cliente Ice del {@code ReportsService} del nodo Analytics (ADR 0014 y 0019). El proxy se crea sin conectar: si el nodo no
 * está, cada llamada falla con {@link NoDisponible} (503) y se recupera sola cuando vuelva.
 */
@Component
public class CodAnalyticsClient implements ResultadosR7 {

    /** Una llamada remota que puede lanzar la excepción tipada del contrato Slice. */
    @FunctionalInterface
    private interface Operacion<T, E extends Exception> {
        T ejecutar() throws E;
    }

    private final Communicator communicator;
    private final ReportsServicePrx proxy;

    public CodAnalyticsClient(@Value("${smartgrid.cod.reports-service-proxy:ReportsService:tcp -h localhost -p 10004}")
                              String proxyConfigurado) {
        if (proxyConfigurado == null || proxyConfigurado.isBlank()) {
            this.communicator = null;
            this.proxy = null;
        } else {
            this.communicator = IceHelper.initialize(Map.of("Ice.Default.InvocationTimeout", "60000"));
            this.proxy = ReportsServicePrx.uncheckedCast(communicator.stringToProxy(proxyConfigurado));
        }
    }

    private <T, E extends Exception> T llamar(Operacion<T, E> operacion) throws E {
        if (proxy == null) {
            throw new NoDisponible("El servicio de análisis no está configurado (smartgrid.cod.reports-service-proxy)", null);
        }
        try {
            return operacion.ejecutar();
        } catch (LocalException e) {
            throw new NoDisponible("El servicio de análisis no responde: " + e.getClass().getSimpleName(), e);
        }
    }

    @Override
    public String iniciar() throws AnalysisInProgressException {
        return llamar(() -> proxy.startAnalysis());
    }

    @Override
    public ExecutionState ejecucion(String id) throws ExecutionNotFoundException {
        return llamar(() -> proxy.getExecution(id));
    }

    @Override
    public List<ExecutionState> ejecuciones() {
        return llamar(() -> List.of(proxy.listExecutions()));
    }

    @Override
    public List<TransformerBalanceRow> balanceTransformadores(String id, String circuito, String transformador, String mes)
            throws ExecutionNotFoundException {
        return llamar(() -> List.of(proxy.getTransformerBalance(id, nz(circuito), nz(transformador), nz(mes))));
    }

    @Override
    public List<CircuitBalanceRow> balanceCircuitos(String id, String circuito, String mes) throws ExecutionNotFoundException {
        return llamar(() -> List.of(proxy.getCircuitBalance(id, nz(circuito), nz(mes))));
    }

    @Override
    public List<CriticalRow> criticos(String id) throws ExecutionNotFoundException {
        return llamar(() -> List.of(proxy.getCriticals(id)));
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    @PreDestroy
    void cerrar() {
        if (communicator != null) {
            communicator.destroy();
        }
    }
}
