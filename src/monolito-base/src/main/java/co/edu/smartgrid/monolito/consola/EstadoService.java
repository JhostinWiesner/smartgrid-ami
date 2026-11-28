package co.edu.smartgrid.monolito.consola;

import co.edu.smartgrid.comun.modelo.Circuito;
import co.edu.smartgrid.comun.modelo.Transformador;
import co.edu.smartgrid.comun.topologia.Topologia;
import co.edu.smartgrid.monolito.estado.CurrentStatusCache;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Arma la vista del estado de la red a partir de la topología (en memoria) y de la {@link CurrentStatusCache}: nunca
 * consulta la base, así que el polling de las 30 consolas no la toca.
 */
@Service
public class EstadoService {

    private final Topologia topologia;
    private final CurrentStatusCache cache;

    public EstadoService(Topologia topologia, CurrentStatusCache cache) {
        this.topologia = topologia;
        this.cache = cache;
    }

    /** Toda la red (administrador). */
    public VistaEstado red(String usuario) {
        return vista("RED", usuario, topologia.circuitos().stream().map(Circuito::id).toList());
    }

    /** Solo los circuitos indicados (operador), en el orden dado. */
    public VistaEstado circuitos(String usuario, List<String> circuitoIds) {
        Set<String> existentes = Set.copyOf(topologia.circuitos().stream().map(Circuito::id).toList());
        return vista("OPERADOR", usuario, circuitoIds.stream().filter(existentes::contains).toList());
    }

    private VistaEstado vista(String alcance, String usuario, List<String> circuitoIds) {
        List<VistaEstado.Circuito> circuitos = new ArrayList<>();
        for (String id : circuitoIds) {
            Circuito c = topologia.circuito(id);
            List<VistaEstado.Transformador> transformadores = new ArrayList<>();
            for (String tid : c.transformadorIds()) {
                Transformador t = topologia.transformador(tid);
                CurrentStatusCache.Elemento e = cache.transformador(tid);
                transformadores.add(new VistaEstado.Transformador(t.id(), t.barrio(), t.capacidadKva().doubleValue(),
                        t.latitud(), t.longitud(), e.estado().name(), e.desde(), e.causaId(), e.causaEmitidoEn()));
            }
            CurrentStatusCache.Elemento ec = cache.circuito(id);
            circuitos.add(new VistaEstado.Circuito(c.id(), c.nombre(), c.zona(), ec.estado().name(), ec.desde(),
                    transformadores, ec.causaId(), ec.causaEmitidoEn()));
        }
        return new VistaEstado(Instant.now(), alcance, usuario, circuitos);
    }
}
