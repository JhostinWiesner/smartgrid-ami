package co.edu.smartgrid.distribuida.worker;

import co.edu.smartgrid.comun.energia.PotenciaMensual;
import smartgrid.analytics.DeviceMonthSum;
import smartgrid.analytics.InvalidResultException;
import smartgrid.analytics.PartialResult;
import smartgrid.analytics.ReportsCoordinatorPrx;
import smartgrid.analytics.TaskAssignment;

import java.util.List;

/** {@link CoordinadorRemoto} sobre el proxy Ice del ReportsCoordinator. */
public final class CoordinadorIce implements CoordinadorRemoto {

    private final ReportsCoordinatorPrx proxy;

    public CoordinadorIce(ReportsCoordinatorPrx proxy) {
        this.proxy = proxy;
    }

    @Override
    public void registrar(String workerId) {
        proxy.registerWorker(workerId);
    }

    @Override
    public Tarea siguiente(String workerId) {
        TaskAssignment a = proxy.nextTask(workerId);
        return new Tarea(a.hasTask, a.analysisActive, a.task.taskId, a.task.executionId, a.task.month);
    }

    @Override
    public void entregar(String taskId, String ejecucionId, String workerId, List<PotenciaMensual> sumas, long filas) {
        DeviceMonthSum[] dto = sumas.stream()
                .map(p -> new DeviceMonthSum(p.dispositivoId(), p.transformadorId(), p.mes().getMonthValue(),
                        p.sumaPotenciaW(), p.lecturas()))
                .toArray(DeviceMonthSum[]::new);
        try {
            proxy.submitPartialResult(new PartialResult(taskId, ejecucionId, workerId, dto, filas));
        } catch (InvalidResultException e) {
            throw new IllegalArgumentException(e.reason, e);
        }
    }

    @Override
    public void informarFallo(String taskId, String ejecucionId, String workerId, String razon) {
        proxy.reportTaskFailure(taskId, ejecucionId, workerId, razon);
    }
}
