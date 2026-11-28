package co.edu.smartgrid.distribuida.cod;

import co.edu.smartgrid.comun.modelo.Circuito;
import co.edu.smartgrid.comun.modelo.EstadoOperativo;
import co.edu.smartgrid.comun.modelo.Transformador;
import co.edu.smartgrid.comun.topologia.Topologia;
import org.springframework.stereotype.Service;
import smartgrid.observer.ElementState;
import smartgrid.observer.StateUpdate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Estado operativo mantenido en memoria del nodo COD a partir de las notificaciones recibidas por Observer Ice.
 */
@Service
public class CodNetworkState {

    /** Tipo de causa de un cambio: un datagrama o un reporte de campo (este gana el empate por instante, ADR 0008). */
    public static final String CAUSA_REPORTE = "FIELD_REPORT";

    public record Elemento(EstadoOperativo estado, Instant desde, String causaId, String causaTipo,
                           Instant causaEmitidoEn) {
        public Elemento(EstadoOperativo estado, Instant desde) {
            this(estado, desde, null, null, null);
        }
    }

    private final Topologia topologia;
    private final Map<String, Elemento> transformadores = new ConcurrentHashMap<>();
    private final Map<String, Elemento> circuitos = new ConcurrentHashMap<>();

    public CodNetworkState(Topologia topologia) {
        this.topologia = topologia;
    }

    /** Aplica el estado completo recibido al suscribirse. @return cuántos elementos cambiaron. */
    public int applySnapshot(ElementState[] snapshot) {
        int aplicados = 0;
        if (snapshot != null) {
            for (ElementState es : snapshot) {
                if (applyElement(es)) {
                    aplicados++;
                }
            }
        }
        return aplicados;
    }

    /** @return true si al menos un elemento cambió (las notificaciones repetidas o viejas se ignoran) */
    public boolean applyUpdate(StateUpdate update) {
        boolean cambio = false;
        if (update != null && update.changes != null) {
            for (ElementState es : update.changes) {
                cambio |= applyElement(es);
            }
        }
        return cambio;
    }

    /**
     * Aplica un cambio solo si es más nuevo que el que ya se tiene, por el instante del datagrama que lo causó
     * ({@code since}). Tras un rebalanceo dos instancias de TelemetryProcessing pueden notificar el mismo elemento; con
     * esta regla el orden de llegada no importa. Desempate como en el ADR 0008: con el mismo instante, un datagrama no
     * reemplaza al vigente y un reporte de campo sí.
     */
    private boolean applyElement(ElementState es) {
        if (es == null) {
            return false;
        }
        EstadoOperativo st = EstadoOperativo.valueOf(es.state);
        Instant since = vacioANulo(es.since) == null ? null : Instant.parse(es.since);
        Elemento nuevo = new Elemento(st, since, vacioANulo(es.causeId), vacioANulo(es.causeKind),
                vacioANulo(es.causeEmittedAt) == null ? null : Instant.parse(es.causeEmittedAt));
        Map<String, Elemento> mapa;
        if ("TRANSFORMADOR".equals(es.elementType)) {
            mapa = transformadores;
        } else if ("CIRCUITO".equals(es.elementType)) {
            mapa = circuitos;
        } else {
            return false;
        }
        boolean[] aplicado = {false};
        mapa.compute(es.elementId, (id, vigente) -> {
            if (esMasNuevo(nuevo, vigente)) {
                aplicado[0] = true;
                return nuevo;
            }
            return vigente;
        });
        return aplicado[0];
    }

    static boolean esMasNuevo(Elemento nuevo, Elemento vigente) {
        if (vigente == null || vigente.desde() == null) {
            return true;
        }
        if (nuevo.desde() == null) {
            return false;
        }
        int c = nuevo.desde().compareTo(vigente.desde());
        return c > 0 || (c == 0 && CAUSA_REPORTE.equals(nuevo.causaTipo()));
    }

    private static String vacioANulo(String s) {
        return (s == null || s.isBlank()) ? null : s;
    }

    public Elemento transformador(String id) {
        return transformadores.getOrDefault(id, new Elemento(EstadoOperativo.NORMAL, null));
    }

    public Elemento circuito(String id) {
        return circuitos.getOrDefault(id, new Elemento(EstadoOperativo.NORMAL, null));
    }

    public VistaEstado red(String usuario) {
        return vista("RED", usuario, topologia.circuitos().stream().map(Circuito::id).toList());
    }

    public VistaEstado circuitos(String usuario, List<String> circuitoIds) {
        Set<String> existentes = Set.copyOf(topologia.circuitos().stream().map(Circuito::id).toList());
        return vista("OPERADOR", usuario, circuitoIds.stream().filter(existentes::contains).toList());
    }

    private VistaEstado vista(String alcance, String usuario, List<String> circuitoIds) {
        List<VistaEstado.Circuito> lista = new ArrayList<>();
        for (String id : circuitoIds) {
            Circuito c = topologia.circuito(id);
            List<VistaEstado.Transformador> trafos = new ArrayList<>();
            for (String tid : c.transformadorIds()) {
                Transformador t = topologia.transformador(tid);
                Elemento e = transformador(tid);
                trafos.add(new VistaEstado.Transformador(t.id(), t.barrio(), t.capacidadKva().doubleValue(),
                        t.latitud(), t.longitud(), e.estado().name(), e.desde(), e.causaId(), e.causaEmitidoEn()));
            }
            Elemento ec = circuito(id);
            lista.add(new VistaEstado.Circuito(c.id(), c.nombre(), c.zona(), ec.estado().name(), ec.desde(), trafos,
                    ec.causaId(), ec.causaEmitidoEn()));
        }
        return new VistaEstado(Instant.now(), alcance, usuario, lista);
    }

    public void clear() {
        transformadores.clear();
        circuitos.clear();
    }
}
