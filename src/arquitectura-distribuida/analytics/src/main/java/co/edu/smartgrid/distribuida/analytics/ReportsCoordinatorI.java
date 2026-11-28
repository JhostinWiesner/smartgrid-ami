package co.edu.smartgrid.distribuida.analytics;

import co.edu.smartgrid.comun.energia.PotenciaMensual;
import co.edu.smartgrid.distribuida.analytics.CoordinadorAnalisis.Asignacion;
import com.zeroc.Ice.Current;
import org.springframework.stereotype.Component;
import smartgrid.analytics.AnalyticsTask;
import smartgrid.analytics.DeviceMonthSum;
import smartgrid.analytics.InvalidResultException;
import smartgrid.analytics.PartialResult;
import smartgrid.analytics.ReportsCoordinator;
import smartgrid.analytics.TaskAssignment;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Servant Ice que usan los AnalyticsWorker: registrarse, pedir tareas y devolver resultados parciales (ADR 0019). */
@Component
public class ReportsCoordinatorI implements ReportsCoordinator {

    private static final String[] TODOS = new String[0];

    private final AnalisisServicio servicio;

    public ReportsCoordinatorI(AnalisisServicio servicio) {
        this.servicio = servicio;
    }

    @Override
    public void registerWorker(String workerId, Current current) {
        servicio.registrar(workerId);
    }

    @Override
    public TaskAssignment nextTask(String workerId, Current current) {
        Optional<Asignacion> a = servicio.siguiente(workerId);
        if (a.isPresent()) {
            AnalyticsTask t = new AnalyticsTask(a.get().taskId(), servicio.ejecucionActual(), a.get().mes(), TODOS);
            return new TaskAssignment(true, true, t);
        }
        return new TaskAssignment(false, servicio.hayEnCurso(), new AnalyticsTask("", "", 0, TODOS));
    }

    @Override
    public void submitPartialResult(PartialResult result, Current current) throws InvalidResultException {
        try {
            List<PotenciaMensual> sumas = new ArrayList<>(result.sums.length);
            for (DeviceMonthSum s : result.sums) {
                sumas.add(new PotenciaMensual(s.deviceId, s.transformerId,
                        YearMonth.of(CoordinadorAnalisis.ANIO, s.month), s.powerSumW, s.readings));
            }
            servicio.recibir(result.taskId, result.executionId, result.workerId, sumas, result.rowsRead);
        } catch (IllegalArgumentException | java.time.DateTimeException e) {
            throw new InvalidResultException(e.getMessage());
        }
    }

    @Override
    public void reportTaskFailure(String taskId, String executionId, String workerId, String reason, Current current) {
        servicio.fallo(taskId, executionId, workerId, reason);
    }
}
