package co.edu.smartgrid.distribuida.analytics;

import com.zeroc.Ice.Current;
import org.springframework.stereotype.Component;
import smartgrid.analytics.AnalysisInProgressException;
import smartgrid.analytics.CircuitBalanceRow;
import smartgrid.analytics.CriticalRow;
import smartgrid.analytics.ExecutionNotFoundException;
import smartgrid.analytics.ExecutionState;
import smartgrid.analytics.ReportsService;
import smartgrid.analytics.TransformerBalanceRow;

import java.util.UUID;

/** Resultados de R7 hacia la COD (ADR 0014): consulta de ejecuciones, balances y críticos. */
@Component
public class ReportsServiceI implements ReportsService {

    private final AnalisisServicio servicio;
    private final AnalisisRepository repo;

    public ReportsServiceI(AnalisisServicio servicio, AnalisisRepository repo) {
        this.servicio = servicio;
        this.repo = repo;
    }

    @Override
    public String startAnalysis(Current current) throws AnalysisInProgressException {
        try {
            return servicio.iniciar().toString();
        } catch (AnalisisServicio.EnCurso e) {
            throw new AnalysisInProgressException(e.getMessage());
        }
    }

    @Override
    public ExecutionState getExecution(String executionId, Current current) throws ExecutionNotFoundException {
        return conLecturasEnCurso(repo.buscar(id(executionId))
                .orElseThrow(() -> new ExecutionNotFoundException("Ejecución inexistente: " + executionId)));
    }

    @Override
    public ExecutionState[] listExecutions(Current current) {
        return repo.listar().stream().map(this::conLecturasEnCurso).toArray(ExecutionState[]::new);
    }

    @Override
    public TransformerBalanceRow[] getTransformerBalance(String executionId, String circuitId, String transformerId,
                                                         String month, Current current) throws ExecutionNotFoundException {
        UUID id = existente(executionId);
        return repo.balanceTransformadores(id, circuitId, transformerId, month).toArray(TransformerBalanceRow[]::new);
    }

    @Override
    public CircuitBalanceRow[] getCircuitBalance(String executionId, String circuitId, String month, Current current)
            throws ExecutionNotFoundException {
        UUID id = existente(executionId);
        return repo.balanceCircuitos(id, circuitId, month).toArray(CircuitBalanceRow[]::new);
    }

    @Override
    public CriticalRow[] getCriticals(String executionId, Current current) throws ExecutionNotFoundException {
        UUID id = existente(executionId);
        return repo.criticos(id).toArray(CriticalRow[]::new);
    }

    /** Mientras corre, las lecturas todavía no están en la base: se informan las del coordinador. */
    private ExecutionState conLecturasEnCurso(ExecutionState e) {
        if (e.readings < 0) {
            e.readings = servicio.lecturasEnCurso(UUID.fromString(e.executionId));
        }
        return e;
    }

    private UUID existente(String executionId) throws ExecutionNotFoundException {
        UUID id = id(executionId);
        if (repo.buscar(id).isEmpty()) {
            throw new ExecutionNotFoundException("Ejecución inexistente: " + executionId);
        }
        return id;
    }

    private static UUID id(String s) throws ExecutionNotFoundException {
        try {
            return UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            throw new ExecutionNotFoundException("Ejecución inexistente: " + s);
        }
    }
}
