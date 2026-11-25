package co.edu.smartgrid.comun.topologia;

import co.edu.smartgrid.comun.csv.Csv;
import co.edu.smartgrid.comun.modelo.Circuito;
import co.edu.smartgrid.comun.modelo.Dispositivo;
import co.edu.smartgrid.comun.modelo.TipoDispositivo;
import co.edu.smartgrid.comun.modelo.Transformador;
import org.apache.commons.csv.CSVRecord;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Topología de la red: circuitos, transformadores y dispositivos (medidores y macromedidores). Inmutable.
 * Los ids se usan tal cual: no se normalizan (ver docs/calidad-datos.md).
 */
public final class Topologia {

    private final Map<String, Circuito> circuitos;
    private final Map<String, Transformador> transformadores;
    private final Map<String, Dispositivo> dispositivos;

    private Topologia(Map<String, Circuito> c, Map<String, Transformador> t, Map<String, Dispositivo> d) {
        this.circuitos = Collections.unmodifiableMap(c);
        this.transformadores = Collections.unmodifiableMap(t);
        this.dispositivos = Collections.unmodifiableMap(d);
    }

    /** Carga circuitos.csv, transformadores.csv y medidores.csv desde el directorio indicado. */
    public static Topologia cargar(Path directorioData) {
        Map<String, List<String>> medidoresPorTrafo = new LinkedHashMap<>();
        Map<String, Dispositivo> dispositivos = new LinkedHashMap<>();
        for (CSVRecord r : Csv.leer(directorioData.resolve("medidores.csv"))) {
            String id = r.get("meter_id");
            String trafo = r.get("transformer_id");
            dispositivos.put(id, new Dispositivo(id, trafo, TipoDispositivo.MEDIDOR, r.get("tipo_usuario"),
                    Integer.valueOf(r.get("estrato")), Double.valueOf(r.get("latitud")),
                    Double.valueOf(r.get("longitud"))));
            medidoresPorTrafo.computeIfAbsent(trafo, k -> new ArrayList<>()).add(id);
        }

        Map<String, Transformador> transformadores = new LinkedHashMap<>();
        Map<String, List<String>> trafosPorCircuito = new LinkedHashMap<>();
        for (CSVRecord r : Csv.leer(directorioData.resolve("transformadores.csv"))) {
            String id = r.get("transformer_id");
            String macro = r.get("macromedidor_id");
            String circuito = r.get("circuit_id");
            transformadores.put(id, new Transformador(id, circuito, macro, new BigDecimal(r.get("capacidad_kva")),
                    Double.parseDouble(r.get("latitud")), Double.parseDouble(r.get("longitud")),
                    r.get("barrio"), medidoresPorTrafo.getOrDefault(id, List.of())));
            dispositivos.put(macro, new Dispositivo(macro, id, TipoDispositivo.MACROMEDIDOR, null, null, null, null));
            trafosPorCircuito.computeIfAbsent(circuito, k -> new ArrayList<>()).add(id);
        }
        for (String trafo : medidoresPorTrafo.keySet()) {
            if (!transformadores.containsKey(trafo)) {
                throw new IllegalStateException("Medidores de un transformador inexistente: " + trafo);
            }
        }

        Map<String, Circuito> circuitos = new LinkedHashMap<>();
        for (CSVRecord r : Csv.leer(directorioData.resolve("circuitos.csv"))) {
            String id = r.get("circuit_id");
            circuitos.put(id, new Circuito(id, r.get("nombre"), r.get("subestacion_id"), r.get("zona"),
                    new BigDecimal(r.get("tension_nominal_kv")), trafosPorCircuito.getOrDefault(id, List.of())));
        }
        return new Topologia(circuitos, transformadores, dispositivos);
    }

    public Collection<Circuito> circuitos() {
        return circuitos.values();
    }

    public Collection<Transformador> transformadores() {
        return transformadores.values();
    }

    public Collection<Dispositivo> dispositivos() {
        return dispositivos.values();
    }

    public Circuito circuito(String id) {
        Circuito c = circuitos.get(id);
        if (c == null) {
            throw new IllegalArgumentException("Circuito inexistente: " + id);
        }
        return c;
    }

    public Transformador transformador(String id) {
        Transformador t = transformadores.get(id);
        if (t == null) {
            throw new IllegalArgumentException("Transformador inexistente: " + id);
        }
        return t;
    }

    public Optional<Dispositivo> dispositivo(String id) {
        return Optional.ofNullable(dispositivos.get(id));
    }

    /** Validación de ingesta (RF1.2): el id debe existir exactamente como está en la topología. */
    public boolean existeDispositivo(String id) {
        return dispositivos.containsKey(id);
    }

    /**
     * Validación de ingesta de un datagrama: el dispositivo existe y pertenece al transformador indicado, o es un
     * medidor sintético ({@link DispositivoSintetico}) asociado a un transformador existente. Sin normalizar ids.
     */
    public boolean admiteDispositivo(String dispositivoId, String transformadorId) {
        Dispositivo d = dispositivos.get(dispositivoId);
        if (d != null) {
            return d.transformadorId().equals(transformadorId);
        }
        return DispositivoSintetico.transformadorDe(dispositivoId)
                .filter(t -> t.equals(transformadorId) && transformadores.containsKey(t)).isPresent();
    }

    public boolean existeTransformador(String id) {
        return transformadores.containsKey(id);
    }
}
