package co.edu.smartgrid.distribuida.worker;

import co.edu.smartgrid.comun.energia.PotenciaMensual;

import java.util.List;

/** Lo que el worker necesita del ReportsCoordinator (por Ice en producción, falso en las pruebas). */
public interface CoordinadorRemoto {

    /** Tarea entregada; {@code hayTarea} falso significa que no hay nada ahora ({@code activo} dice si hay análisis). */
    record Tarea(boolean hayTarea, boolean activo, String taskId, String ejecucionId, int mes) { }

    void registrar(String workerId);

    Tarea siguiente(String workerId);

    /** @throws IllegalArgumentException si el coordinador rechaza el resultado (no se reintenta) */
    void entregar(String taskId, String ejecucionId, String workerId, List<PotenciaMensual> sumas, long filas);

    void informarFallo(String taskId, String ejecucionId, String workerId, String razon);
}
