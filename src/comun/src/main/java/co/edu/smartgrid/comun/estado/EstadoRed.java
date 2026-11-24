package co.edu.smartgrid.comun.estado;

import co.edu.smartgrid.comun.modelo.Circuito;
import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.EstadoOperativo;
import co.edu.smartgrid.comun.modelo.Transformador;
import co.edu.smartgrid.comun.topologia.Topologia;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Estado de la red (R4): funciones puras de agregación. */
public final class EstadoRed {

    private EstadoRed() { }

    /**
     * Estado de un dispositivo = el de su último datagrama. Un código desconocido no cambia el estado,
     * así que se conserva el del último datagrama interpretable. Sin datagramas: NORMAL.
     */
    public static EstadoOperativo estadoDispositivo(Collection<Datagrama> datagramas, ReglasEstado reglas) {
        List<Datagrama> orden = new ArrayList<>(datagramas);
        orden.sort(Comparator.comparing(Datagrama::timestamp)
                .thenComparing(Datagrama::emitidoEn, Comparator.nullsFirst(Comparator.naturalOrder())));
        EstadoOperativo estado = EstadoOperativo.NORMAL;
        for (Datagrama d : orden) {
            estado = reglas.interpretar(d.codigoEvento()).estado().orElse(estado);
        }
        return estado;
    }

    /** Estado de cada transformador = el más severo de sus dispositivos (medidores y macromedidor). */
    public static Map<String, EstadoOperativo> porTransformador(Topologia topologia, ReglasEstado reglas,
                                                                Map<String, EstadoOperativo> estadoDispositivos) {
        Map<String, EstadoOperativo> out = new LinkedHashMap<>();
        for (Transformador t : topologia.transformadores()) {
            List<EstadoOperativo> estados = new ArrayList<>();
            estados.add(estadoDispositivos.getOrDefault(t.macromedidorId(), EstadoOperativo.NORMAL));
            for (String m : t.medidorIds()) {
                estados.add(estadoDispositivos.getOrDefault(m, EstadoOperativo.NORMAL));
            }
            out.put(t.id(), reglas.masSevero(estados));
        }
        return out;
    }

    /** Estado de cada circuito = el más severo de sus transformadores. */
    public static Map<String, EstadoOperativo> porCircuito(Topologia topologia, ReglasEstado reglas,
                                                           Map<String, EstadoOperativo> estadoTransformadores) {
        Map<String, EstadoOperativo> out = new LinkedHashMap<>();
        for (Circuito c : topologia.circuitos()) {
            List<EstadoOperativo> estados = new ArrayList<>();
            for (String t : c.transformadorIds()) {
                estados.add(estadoTransformadores.getOrDefault(t, EstadoOperativo.NORMAL));
            }
            out.put(c.id(), reglas.masSevero(estados));
        }
        return out;
    }
}
