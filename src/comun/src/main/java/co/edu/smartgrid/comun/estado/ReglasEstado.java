package co.edu.smartgrid.comun.estado;

import co.edu.smartgrid.comun.csv.Csv;
import co.edu.smartgrid.comun.modelo.CodigoEvento;
import co.edu.smartgrid.comun.modelo.EstadoOperativo;
import co.edu.smartgrid.comun.modelo.Retencion;
import org.apache.commons.csv.CSVRecord;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Reglas de R4 cargadas de configuración (ADR 0008): código de evento → estado, prioridad, categoría y retención,
 * y severidad de los estados. No hay condicionales por código: un evento nuevo se agrega editando el CSV.
 *
 * <p>Columnas de {@code estados-evento.csv}: {@code codigo_evento, estado} y, opcionales, {@code prioridad},
 * {@code categoria}, {@code retencion} (por defecto, la que corresponde al estado: ADVERTENCIA → TRANSITORIO,
 * CORTE → HASTA_RESTABLECIMIENTO, SOSPECHA_FRAUDE → PERSISTENTE) y {@code ruta_prioritaria} (true o false; por defecto
 * false: el código viaja por la ruta prioritaria del transporte, ADR 0008).
 */
public final class ReglasEstado {

    public static final String PRIORIDAD_CODIGO_DESCONOCIDO = "Media";

    private static final String RECURSO_ESTADOS = "/config/estados-evento.csv";
    private static final String RECURSO_SEVERIDAD = "/config/severidad-estados.csv";

    private record Configuracion(EstadoOperativo estado, Optional<String> prioridad, Optional<String> categoria,
                                 Optional<Retencion> retencion, boolean rutaPrioritaria) { }

    private final Map<String, Configuracion> porCodigo;
    private final Map<EstadoOperativo, Integer> severidad;

    private ReglasEstado(Map<String, Configuracion> porCodigo, Map<EstadoOperativo, Integer> severidad) {
        this.porCodigo = Collections.unmodifiableMap(porCodigo);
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
        Map<String, Configuracion> porCodigo = new HashMap<>();
        for (CSVRecord r : estados) {
            EstadoOperativo estado = EstadoOperativo.valueOf(r.get("estado"));
            Optional<Retencion> retencion = estado == EstadoOperativo.NORMAL ? Optional.empty()
                    : opcional(r, "retencion").map(Retencion::valueOf).or(() -> Retencion.deEstado(estado));
            porCodigo.put(r.get("codigo_evento"), new Configuracion(estado, opcional(r, "prioridad"),
                    opcional(r, "categoria"), retencion,
                    opcional(r, "ruta_prioritaria").map(Boolean::parseBoolean).orElse(false)));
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

    private static Optional<String> opcional(CSVRecord r, String columna) {
        if (!r.isMapped(columna) || !r.isSet(columna) || r.get(columna).isBlank()) {
            return Optional.empty();
        }
        return Optional.of(r.get(columna));
    }

    /** Un código desconocido no se rechaza: se registra como CODIGO_DESCONOCIDO, prioridad Media, sin efecto. */
    public InterpretacionEvento interpretar(String codigo) {
        Configuracion c = codigo == null ? null : porCodigo.get(codigo);
        if (c == null) {
            return new InterpretacionEvento(CodigoEvento.DESCONOCIDO, Optional.empty(), true,
                    Optional.of(PRIORIDAD_CODIGO_DESCONOCIDO), Optional.empty(), Optional.empty(), false);
        }
        return new InterpretacionEvento(codigo, Optional.of(c.estado()), false, c.prioridad(), c.categoria(),
                c.retencion(), c.rutaPrioritaria());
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

    private EstadoOperativo mayor(EstadoOperativo a, EstadoOperativo b) {
        return severidad(a) >= severidad(b) ? a : b;
    }

    // ---- retención (ADR 0008) -----------------------------------------------------------------------------

    /** Estado efectivo de un dispositivo: el más severo de sus dos capas. */
    public EstadoOperativo efectivo(EstadoDispositivo d) {
        return mayor(d.vigente(), d.persistente());
    }

    /**
     * Aplica un datagrama del dispositivo. Un código desconocido no cambia nada. Cualquier datagrama conocido
     * significa que el dispositivo transmite: limpia la capa vigente (ADVERTENCIA y CORTE) y la reemplaza por el
     * estado del código, salvo que este sea NORMAL o persistente. Un código persistente (TAMPER_ALARM) sube la capa
     * persistente. Un datagrama que no es estrictamente posterior al último aplicado a la capa vigente (más antiguo
     * o del mismo instante; desempate del ADR 0008) no la modifica, pero sí puede subir la persistente.
     */
    public EstadoDispositivo aplicarDatagrama(EstadoDispositivo actual, String codigoEvento, Instant ts) {
        InterpretacionEvento i = interpretar(codigoEvento);
        if (i.desconocido()) {
            return actual;
        }
        EstadoOperativo estado = i.estado().orElseThrow();
        boolean persistente = i.retencion().filter(r -> r == Retencion.PERSISTENTE).isPresent();
        EstadoOperativo capaPersistente = persistente ? mayor(actual.persistente(), estado) : actual.persistente();
        if (!esPosterior(actual, ts)) {
            return new EstadoDispositivo(actual.vigente(), capaPersistente, actual.vigenteDesde());
        }
        EstadoOperativo vigente = (persistente || estado == EstadoOperativo.NORMAL) ? EstadoOperativo.NORMAL : estado;
        return new EstadoDispositivo(vigente, capaPersistente, ts);
    }

    /**
     * Aplica un reporte de campo al dispositivo indicado. No es una transmisión del dispositivo: un reporte
     * persistente (fraude) sube la capa persistente; uno transitorio o hasta restablecimiento fija la capa vigente
     * (si no es anterior al último evento) y lo limpia la siguiente transmisión del dispositivo.
     */
    public EstadoDispositivo aplicarReporte(EstadoDispositivo actual, EventoCampo evento, Instant ocurridoEn) {
        EstadoOperativo estado = evento.estado();
        if (evento.retencion() == Retencion.PERSISTENTE) {
            return new EstadoDispositivo(actual.vigente(), mayor(actual.persistente(), estado), actual.vigenteDesde());
        }
        if (!esMasNuevo(actual, ocurridoEn)) {
            return actual;
        }
        return new EstadoDispositivo(estado, actual.persistente(), ocurridoEn);
    }

    /**
     * Desempate (ADR 0008): una lectura solo reemplaza la capa vigente si es ESTRICTAMENTE posterior a su
     * {@code vigenteDesde}; con el mismo instante no la termina.
     */
    private static boolean esPosterior(EstadoDispositivo actual, Instant ts) {
        return actual.vigenteDesde() == null || ts.isAfter(actual.vigenteDesde());
    }

    /** Un reporte de campo también se aplica con el mismo instante (gana el empate frente a una lectura). */
    private static boolean esMasNuevo(EstadoDispositivo actual, Instant ts) {
        return actual.vigenteDesde() == null || !ts.isBefore(actual.vigenteDesde());
    }
}
