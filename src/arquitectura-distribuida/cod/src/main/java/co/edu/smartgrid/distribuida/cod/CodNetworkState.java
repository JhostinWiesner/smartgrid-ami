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

    public record Elemento(EstadoOperativo estado, Instant desde) { }

    private final Topologia topologia;
    private final Map<String, Elemento> transformadores = new ConcurrentHashMap<>();
    private final Map<String, Elemento> circuitos = new ConcurrentHashMap<>();

    public CodNetworkState(Topologia topologia) {
        this.topologia = topologia;
    }

    public void applySnapshot(ElementState[] snapshot) {
        if (snapshot == null) {
            return;
        }
        for (ElementState es : snapshot) {
            applyElement(es);
        }
    }

    public void applyUpdate(StateUpdate update) {
        if (update == null || update.changes == null) {
            return;
        }
        for (ElementState es : update.changes) {
            applyElement(es);
        }
    }

    private void applyElement(ElementState es) {
        if (es == null) {
            return;
        }
        EstadoOperativo st = EstadoOperativo.valueOf(es.state);
        Instant since = (es.since == null || es.since.isBlank()) ? null : Instant.parse(es.since);
        if ("TRANSFORMADOR".equals(es.elementType)) {
            transformadores.put(es.elementId, new Elemento(st, since));
        } else if ("CIRCUITO".equals(es.elementType)) {
            circuitos.put(es.elementId, new Elemento(st, since));
        }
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
                        t.latitud(), t.longitud(), e.estado().name(), e.desde()));
            }
            Elemento ec = circuito(id);
            lista.add(new VistaEstado.Circuito(c.id(), c.nombre(), c.zona(), ec.estado().name(), ec.desde(), trafos));
        }
        return new VistaEstado(Instant.now(), alcance, usuario, lista);
    }

    public void clear() {
        transformadores.clear();
        circuitos.clear();
    }
}
