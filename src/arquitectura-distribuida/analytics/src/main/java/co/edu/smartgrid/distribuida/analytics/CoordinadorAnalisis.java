package co.edu.smartgrid.distribuida.analytics;

import co.edu.smartgrid.comun.energia.PotenciaMensual;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Estado de una ejecución del análisis anual (ADR 0019): 12 tareas, una por mes de 2025, que los workers piden de a una.
 * Una tarea sin resultado tras {@code plazo} vuelve a la cola; un resultado repetido de la misma tarea se ignora; una
 * tarea que falla {@code maxIntentos} veces deja la ejecución fallida. No usa red ni base de datos y es seguro entre hilos.
 */
public final class CoordinadorAnalisis {

    /** Año que cubre el análisis (la tabla solo tiene particiones de 2025, ADR 0015). */
    public static final int ANIO = 2025;

    public enum Recepcion { ACEPTADO, DUPLICADO }

    /** Tarea entregada a un worker. */
    public record Asignacion(String taskId, int mes) { }

    private enum Estado { PENDIENTE, ASIGNADA, HECHA }

    private static final class Tarea {
        final String id;
        final int mes;
        Estado estado = Estado.PENDIENTE;
        Instant asignadaEn;
        int intentos;

        Tarea(String id, int mes) {
            this.id = id;
            this.mes = mes;
        }
    }

    private final String ejecucionId;
    private final Duration plazo;
    private final int maxIntentos;
    private final Clock reloj;
    private final Map<String, Tarea> tareas = new LinkedHashMap<>();
    private final Set<String> workers = new HashSet<>();
    private final Set<String> workersQueEntregaron = new HashSet<>();
    private final List<PotenciaMensual> parciales = new ArrayList<>();
    private long lecturas;
    private int hechas;
    private String motivoFallo;

    public CoordinadorAnalisis(String ejecucionId, Duration plazo, int maxIntentos, Clock reloj) {
        this.ejecucionId = ejecucionId;
        this.plazo = plazo;
        this.maxIntentos = maxIntentos;
        this.reloj = reloj;
        for (int mes = 1; mes <= 12; mes++) {
            String id = String.format("M%02d", mes);
            tareas.put(id, new Tarea(id, mes));
        }
    }

    public String ejecucionId() {
        return ejecucionId;
    }

    public int totalTareas() {
        return tareas.size();
    }

    public synchronized void registrar(String workerId) {
        workers.add(workerId);
    }

    public synchronized int workersRegistrados() {
        return workers.size();
    }

    /** Siguiente tarea para el worker: una pendiente o una asignada cuyo plazo venció. Vacío si no hay ninguna ahora. */
    public synchronized Optional<Asignacion> siguiente(String workerId) {
        if (motivoFallo != null) {
            return Optional.empty();
        }
        workers.add(workerId);
        Instant ahora = reloj.instant();
        for (Tarea t : tareas.values()) {
            boolean vencida = t.estado == Estado.ASIGNADA && Duration.between(t.asignadaEn, ahora).compareTo(plazo) > 0;
            if (t.estado == Estado.PENDIENTE || vencida) {
                t.estado = Estado.ASIGNADA;
                t.asignadaEn = ahora;
                return Optional.of(new Asignacion(t.id, t.mes));
            }
        }
        return Optional.empty();
    }

    /**
     * Registra el resultado de una tarea. El primero que llega gana: uno repetido (o tardío tras una reasignación) se ignora.
     *
     * @throws IllegalArgumentException si la ejecución o la tarea no existen, o una suma es de otro mes
     */
    public synchronized Recepcion recibir(String taskId, String ejecucion, String workerId, List<PotenciaMensual> sumas,
                                          long filasLeidas) {
        if (!ejecucionId.equals(ejecucion)) {
            throw new IllegalArgumentException("ejecución " + ejecucion + " no es la actual");
        }
        Tarea t = tareas.get(taskId);
        if (t == null) {
            throw new IllegalArgumentException("tarea inexistente: " + taskId);
        }
        YearMonth esperado = YearMonth.of(ANIO, t.mes);
        for (PotenciaMensual p : sumas) {
            if (!esperado.equals(p.mes())) {
                throw new IllegalArgumentException("la tarea " + taskId + " es del mes " + esperado
                        + " y trae una suma del mes " + p.mes());
            }
        }
        if (t.estado == Estado.HECHA) {
            return Recepcion.DUPLICADO;
        }
        t.estado = Estado.HECHA;
        hechas++;
        parciales.addAll(sumas);
        lecturas += filasLeidas;
        workersQueEntregaron.add(workerId);
        return Recepcion.ACEPTADO;
    }

    /** El worker no pudo con la tarea: vuelve a la cola, o falla la ejecución si ya se intentó {@code maxIntentos} veces. */
    public synchronized void fallo(String taskId, String ejecucion, String workerId, String razon) {
        Tarea t = tareas.get(taskId);
        if (t == null || !ejecucionId.equals(ejecucion) || t.estado == Estado.HECHA) {
            return;
        }
        t.intentos++;
        t.estado = Estado.PENDIENTE;
        if (t.intentos >= maxIntentos && motivoFallo == null) {
            motivoFallo = "La tarea " + taskId + " falló " + t.intentos + " veces (último worker " + workerId + "): " + razon;
        }
    }

    public synchronized boolean completo() {
        return hechas == tareas.size();
    }

    public synchronized boolean fallida() {
        return motivoFallo != null;
    }

    public synchronized String motivoFallo() {
        return motivoFallo;
    }

    public synchronized long lecturas() {
        return lecturas;
    }

    public synchronized int trabajadoresQueEntregaron() {
        return workersQueEntregaron.size();
    }

    /** Une los parciales (los meses son disjuntos): dispositivo → mes → suma. Solo tiene sentido con la ejecución completa. */
    public synchronized Map<String, Map<YearMonth, PotenciaMensual>> potencia() {
        Map<String, Map<YearMonth, PotenciaMensual>> out = new HashMap<>();
        for (PotenciaMensual p : parciales) {
            out.computeIfAbsent(p.dispositivoId(), k -> new HashMap<>()).put(p.mes(), p);
        }
        return out;
    }
}
