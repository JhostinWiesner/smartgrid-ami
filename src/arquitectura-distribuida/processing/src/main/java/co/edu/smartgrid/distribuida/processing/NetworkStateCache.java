package co.edu.smartgrid.distribuida.processing;

import co.edu.smartgrid.comun.estado.EstadoDispositivo;
import co.edu.smartgrid.comun.estado.ReglasEstado;
import co.edu.smartgrid.comun.modelo.Circuito;
import co.edu.smartgrid.comun.modelo.EstadoOperativo;
import co.edu.smartgrid.comun.modelo.Transformador;
import co.edu.smartgrid.comun.topologia.DispositivoSintetico;
import co.edu.smartgrid.comun.topologia.Topologia;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Estado vigente en memoria para calcular transiciones de dispositivo → transformador → circuito exactamente con
 * las reglas de {@code comun}. Se reconstruye al arrancar desde {@link PersistenceAPI#loadAllStates()}.
 */
@Service
public class NetworkStateCache implements ApplicationRunner {

    public static final String DISPOSITIVO = "DISPOSITIVO";
    public static final String TRANSFORMADOR = "TRANSFORMADOR";
    public static final String CIRCUITO = "CIRCUITO";

    public record Elemento(EstadoOperativo estado, Instant desde) { }

    public record CalculoTransformador(String transformadorId, Map<String, EstadoDispositivo> dispositivos,
                                       Map<EstadoOperativo, Integer> conteo, EstadoOperativo anterior,
                                       EstadoOperativo nuevo, Instant desde) {
        public boolean cambia() {
            return anterior != nuevo;
        }
    }

    public record CalculoCircuito(String circuitoId, Map<EstadoOperativo, Integer> conteo, EstadoOperativo anterior,
                                  EstadoOperativo nuevo, Instant desde) {
        public boolean cambia() {
            return anterior != nuevo;
        }
    }

    private final ReglasEstado reglas;
    private final Topologia topologia;
    private final PersistenceAPI persistence;

    private final Map<String, EstadoDispositivo> dispositivos = new ConcurrentHashMap<>();
    private final Map<String, Elemento> transformadores = new ConcurrentHashMap<>();
    private final Map<String, Elemento> circuitos = new ConcurrentHashMap<>();
    private final Map<String, Map<EstadoOperativo, Integer>> conteoTransformador = new ConcurrentHashMap<>();
    private final Map<String, Map<EstadoOperativo, Integer>> conteoCircuito = new ConcurrentHashMap<>();

    public NetworkStateCache(ReglasEstado reglas, Topologia topologia, PersistenceAPI persistence) {
        this.reglas = reglas;
        this.topologia = topologia;
        this.persistence = persistence;
    }

    @Override
    public void run(ApplicationArguments args) {
        cargar();
    }

    public EstadoDispositivo dispositivo(String dispositivoId) {
        return dispositivos.getOrDefault(dispositivoId, EstadoDispositivo.NORMAL);
    }

    public EstadoOperativo estadoDispositivo(String dispositivoId) {
        return reglas.efectivo(dispositivo(dispositivoId));
    }

    public Elemento transformador(String transformadorId) {
        return transformadores.getOrDefault(transformadorId, new Elemento(EstadoOperativo.NORMAL, null));
    }

    public Elemento circuito(String circuitoId) {
        return circuitos.getOrDefault(circuitoId, new Elemento(EstadoOperativo.NORMAL, null));
    }

    public Map<String, Elemento> snapshotTransformadores() {
        return Map.copyOf(transformadores);
    }

    public Map<String, Elemento> snapshotCircuitos() {
        return Map.copyOf(circuitos);
    }

    public CalculoTransformador calcularTransformador(String transformadorId, Map<String, EstadoDispositivo> nuevos,
                                                      Instant desde) {
        Map<EstadoOperativo, Integer> conteo = copiar(conteoTransformador.get(transformadorId));
        nuevos.forEach((id, nuevo) -> {
            EstadoOperativo antes = estadoDispositivo(id);
            EstadoOperativo despues = reglas.efectivo(nuevo);
            if (antes != despues) {
                restar(conteo, antes);
                sumar(conteo, despues);
            }
        });
        return new CalculoTransformador(transformadorId, Map.copyOf(nuevos), Collections.unmodifiableMap(conteo),
                transformador(transformadorId).estado(), reglas.masSevero(conteo.keySet()), desde);
    }

    public CalculoCircuito calcularCircuito(String circuitoId, EstadoOperativo transformadorAntes,
                                            EstadoOperativo transformadorDespues, Instant desde, CalculoCircuito previo) {
        Map<EstadoOperativo, Integer> conteo = copiar(previo != null ? previo.conteo() : conteoCircuito.get(circuitoId));
        restar(conteo, transformadorAntes);
        sumar(conteo, transformadorDespues);
        EstadoOperativo anterior = previo != null ? previo.nuevo() : circuito(circuitoId).estado();
        return new CalculoCircuito(circuitoId, Collections.unmodifiableMap(conteo), anterior,
                reglas.masSevero(conteo.keySet()), desde);
    }

    public void aplicar(CalculoTransformador t, CalculoCircuito c) {
        dispositivos.putAll(t.dispositivos());
        conteoTransformador.put(t.transformadorId(), t.conteo());
        if (t.cambia()) {
            transformadores.put(t.transformadorId(), new Elemento(t.nuevo(), t.desde()));
        }
        if (c != null) {
            conteoCircuito.put(c.circuitoId(), c.conteo());
            if (c.cambia()) {
                circuitos.put(c.circuitoId(), new Elemento(c.nuevo(), c.desde()));
            }
        }
    }

    public synchronized void cargar() {
        reiniciar();
        List<PersistenceAPI.FilaEstado> filas = persistence.loadAllStates();
        Map<String, Instant> desdeTransformador = new HashMap<>();
        Map<String, Instant> desdeCircuito = new HashMap<>();
        for (PersistenceAPI.FilaEstado f : filas) {
            switch (f.tipo()) {
                case DISPOSITIVO -> {
                    EstadoDispositivo d = EstadoDispositivo.reconstruir(EstadoOperativo.valueOf(f.estado()),
                            EstadoOperativo.valueOf(f.persistente()), f.desde(), reglas);
                    dispositivos.put(f.id(), d);
                    EstadoOperativo ef = reglas.efectivo(d);
                    String trafo = transformadorDe(f.id());
                    if (trafo != null && ef != EstadoOperativo.NORMAL) {
                        sumar(conteoTransformador.computeIfAbsent(trafo, k -> new EnumMap<>(EstadoOperativo.class)), ef);
                    }
                }
                case TRANSFORMADOR -> desdeTransformador.put(f.id(), f.desde());
                case CIRCUITO -> desdeCircuito.put(f.id(), f.desde());
                default -> { }
            }
        }
        for (Transformador t : topologia.transformadores()) {
            Map<EstadoOperativo, Integer> conteo = conteoTransformador.get(t.id());
            EstadoOperativo estado = conteo == null ? EstadoOperativo.NORMAL : reglas.masSevero(conteo.keySet());
            if (estado != EstadoOperativo.NORMAL || desdeTransformador.containsKey(t.id())) {
                transformadores.put(t.id(), new Elemento(estado, desdeTransformador.get(t.id())));
            }
            if (estado != EstadoOperativo.NORMAL) {
                sumar(conteoCircuito.computeIfAbsent(t.circuitoId(), k -> new EnumMap<>(EstadoOperativo.class)), estado);
            }
        }
        for (Circuito c : topologia.circuitos()) {
            Map<EstadoOperativo, Integer> conteo = conteoCircuito.get(c.id());
            EstadoOperativo estado = conteo == null ? EstadoOperativo.NORMAL : reglas.masSevero(conteo.keySet());
            if (estado != EstadoOperativo.NORMAL || desdeCircuito.containsKey(c.id())) {
                circuitos.put(c.id(), new Elemento(estado, desdeCircuito.get(c.id())));
            }
        }
    }

    public synchronized void reiniciar() {
        dispositivos.clear();
        transformadores.clear();
        circuitos.clear();
        conteoTransformador.clear();
        conteoCircuito.clear();
    }

    private String transformadorDe(String dispositivoId) {
        return topologia.dispositivo(dispositivoId).map(d -> d.transformadorId())
                .or(() -> DispositivoSintetico.transformadorDe(dispositivoId)).orElse(null);
    }

    private static Map<EstadoOperativo, Integer> copiar(Map<EstadoOperativo, Integer> origen) {
        Map<EstadoOperativo, Integer> m = new EnumMap<>(EstadoOperativo.class);
        if (origen != null) {
            m.putAll(origen);
        }
        return m;
    }

    private static void sumar(Map<EstadoOperativo, Integer> conteo, EstadoOperativo estado) {
        if (estado != EstadoOperativo.NORMAL) {
            conteo.merge(estado, 1, Integer::sum);
        }
    }

    private static void restar(Map<EstadoOperativo, Integer> conteo, EstadoOperativo estado) {
        if (estado != EstadoOperativo.NORMAL) {
            conteo.computeIfPresent(estado, (k, v) -> v <= 1 ? null : v - 1);
        }
    }
}
