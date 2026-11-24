package co.edu.smartgrid.comun.estado;

import co.edu.smartgrid.comun.csv.Csv;
import co.edu.smartgrid.comun.modelo.CodigoEvento;
import co.edu.smartgrid.comun.modelo.EstadoOperativo;
import org.apache.commons.csv.CSVRecord;

import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Reglas de R4 cargadas de configuración (ADR 0008): código de evento → estado y severidad de los estados.
 * No hay condicionales por código: un evento nuevo se agrega editando el CSV.
 */
public final class ReglasEstado {

    public static final String PRIORIDAD_CODIGO_DESCONOCIDO = "Media";

    private static final String RECURSO_ESTADOS = "/config/estados-evento.csv";
    private static final String RECURSO_SEVERIDAD = "/config/severidad-estados.csv";

    private final Map<String, EstadoOperativo> estadoPorCodigo;
    private final Map<EstadoOperativo, Integer> severidad;

    private ReglasEstado(Map<String, EstadoOperativo> estadoPorCodigo, Map<EstadoOperativo, Integer> severidad) {
        this.estadoPorCodigo = Collections.unmodifiableMap(estadoPorCodigo);
        this.severidad = Collections.unmodifiableMap(severidad);
    }

    /** Configuración incluida en el módulo (classpath). */
    public static ReglasEstado porDefecto() {
        return desde(Csv.leerRecurso(RECURSO_ESTADOS), Csv.leerRecurso(RECURSO_SEVERIDAD));
    }

    /** Configuración desde archivos externos. */
    public static ReglasEstado cargar(Path estadosEvento, Path severidadEstados) {
        return desde(Csv.leer(estadosEvento), Csv.leer(severidadEstados));
    }

    private static ReglasEstado desde(List<CSVRecord> estados, List<CSVRecord> severidades) {
        Map<String, EstadoOperativo> porCodigo = new HashMap<>();
        for (CSVRecord r : estados) {
            porCodigo.put(r.get("codigo_evento"), EstadoOperativo.valueOf(r.get("estado")));
        }
        Map<EstadoOperativo, Integer> sev = new EnumMap<>(EstadoOperativo.class);
        for (CSVRecord r : severidades) {
            sev.put(EstadoOperativo.valueOf(r.get("estado")), Integer.valueOf(r.get("severidad")));
        }
        for (EstadoOperativo e : EstadoOperativo.values()) {
            if (!sev.containsKey(e)) {
                throw new IllegalStateException("Falta la severidad del estado " + e);
            }
        }
        return new ReglasEstado(porCodigo, sev);
    }

    /** Un código desconocido no se rechaza: se registra como CODIGO_DESCONOCIDO, prioridad Media, sin efecto. */
    public InterpretacionEvento interpretar(String codigo) {
        EstadoOperativo estado = codigo == null ? null : estadoPorCodigo.get(codigo);
        if (estado == null) {
            return new InterpretacionEvento(CodigoEvento.DESCONOCIDO, Optional.empty(), true,
                    Optional.of(PRIORIDAD_CODIGO_DESCONOCIDO));
        }
        return new InterpretacionEvento(codigo, Optional.of(estado), false, Optional.empty());
    }

    public int severidad(EstadoOperativo estado) {
        return severidad.get(estado);
    }

    /** El más severo; NORMAL si la colección está vacía. */
    public EstadoOperativo masSevero(Collection<EstadoOperativo> estados) {
        EstadoOperativo mejor = EstadoOperativo.NORMAL;
        for (EstadoOperativo e : estados) {
            if (severidad(e) > severidad(mejor)) {
                mejor = e;
            }
        }
        return mejor;
    }
}
