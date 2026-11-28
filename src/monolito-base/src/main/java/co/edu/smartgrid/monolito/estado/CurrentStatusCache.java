package co.edu.smartgrid.monolito.estado;

import co.edu.smartgrid.comun.estado.EstadoDispositivo;
import co.edu.smartgrid.comun.estado.ReglasEstado;
import co.edu.smartgrid.comun.modelo.EstadoOperativo;
import co.edu.smartgrid.comun.modelo.Circuito;
import co.edu.smartgrid.comun.modelo.Transformador;
import co.edu.smartgrid.comun.topologia.DispositivoSintetico;
import co.edu.smartgrid.comun.topologia.Topologia;
import co.edu.smartgrid.monolito.persistencia.EstadoRepository;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * CurrentStatusCache: el estado vigente de la red como un mapa en memoria del proceso, para que la consola no consulte
 * la base en cada polling. Se carga de {@code operacion.estado_actual} al arrancar y se actualiza <b>después del commit</b>
 * de la transacción que escribe {@code estado_actual} ({@link #aplicar}); si la transacción falla, la caché no cambia.
 *
 * <p>Guarda el {@link EstadoDispositivo} (dos capas) de cada dispositivo que ha transmitido, y por transformador y por
 * circuito el estado efectivo y un conteo de elementos no normales por estado: el estado de un transformador es el más
 * severo de sus dispositivos y el de un circuito, el más severo de sus transformadores, sin recorrerlos.
 * Las escrituras se hacen con el lock del transformador (y, si cambia, el del circuito) tomado: ver
 * {@link BloqueosPorElemento}.
 */
@Component
public class CurrentStatusCache {

    /**
     * Estado efectivo de un transformador o circuito y desde cuándo (instante del dato que lo cambió), con el id y el
     * {@code emitidoEn} del datagrama o reporte de campo que lo causó (nulos si el estado viene de la base al arrancar).
     * Sirven para medir la latencia de notificación (E3).
     */
    public record Elemento(EstadoOperativo estado, Instant desde, String causaId, Instant causaEmitidoEn) {
        public Elemento(EstadoOperativo estado, Instant desde) {
            this(estado, desde, null, null);
        }
    }

    /** Efecto de nuevos estados de dispositivos de un transformador, calculado sin modificar la caché. */
    public record CalculoTransformador(String transformadorId, Map<String, EstadoDispositivo> dispositivos,
                                       Map<EstadoOperativo, Integer> conteo, EstadoOperativo anterior,
                                       EstadoOperativo nuevo, Instant desde, String causaId, Instant causaEmitidoEn) {
        public boolean cambia() {
            return anterior != nuevo;
        }
    }

    /** Efecto de un cambio de estado de un transformador sobre su circuito. */
    public record CalculoCircuito(String circuitoId, Map<EstadoOperativo, Integer> conteo, EstadoOperativo anterior,
                                  EstadoOperativo nuevo, Instant desde, String causaId, Instant causaEmitidoEn) {
        public boolean cambia() {
            return anterior != nuevo;
        }
    }

    private final ReglasEstado reglas;
    private final Topologia topologia;
    private final EstadoRepository repositorio;

    private final Map<String, EstadoDispositivo> dispositivos = new ConcurrentHashMap<>();
    private final Map<String, Elemento> transformadores = new ConcurrentHashMap<>();
    private final Map<String, Elemento> circuitos = new ConcurrentHashMap<>();
    private final Map<String, Map<EstadoOperativo, Integer>> conteoTransformador = new ConcurrentHashMap<>();
    private final Map<String, Map<EstadoOperativo, Integer>> conteoCircuito = new ConcurrentHashMap<>();

    public CurrentStatusCache(ReglasEstado reglas, Topologia topologia, EstadoRepository repositorio) {
        this.reglas = reglas;
        this.topologia = topologia;
        this.repositorio = repositorio;
    }

    // ---- lectura --------------------------------------------------------------------------------------------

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

    // ---- cálculo (sin modificar) ----------------------------------------------------------------------------

    /**
     * Estado de un transformador tras cambiar el estado de algunos de sus dispositivos. Debe llamarse con el lock del
     * transformador tomado.
     *
     * @param nuevos estado resultante de cada dispositivo tocado (incluidos los que no cambiaron de estado efectivo)
     * @param desde  instante del dato que provoca el cambio
     * @param causaId id del datagrama o reporte que provoca el cambio (nulo si no hay transición)
     * @param causaEmitidoEn su {@code emitidoEn}
     */
    public CalculoTransformador calcularTransformador(String transformadorId, Map<String, EstadoDispositivo> nuevos,
                                                     Instant desde, String causaId, Instant causaEmitidoEn) {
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
                transformador(transformadorId).estado(), reglas.masSevero(conteo.keySet()), desde, causaId,
                causaEmitidoEn);
    }

    /**
     * Estado de un circuito tras cambiar el estado efectivo de uno de sus transformadores. Debe llamarse con el lock del
     * circuito tomado (la caché de los demás transformadores del circuito ya está al día).
     *
     * @param previo cálculo anterior del mismo circuito dentro de la misma transacción (otro transformador del lote),
     *               aún no aplicado a la caché; nulo si es el primero
     */
    public CalculoCircuito calcularCircuito(String circuitoId, EstadoOperativo transformadorAntes,
                                           EstadoOperativo transformadorDespues, Instant desde, String causaId,
                                           Instant causaEmitidoEn, CalculoCircuito previo) {
        Map<EstadoOperativo, Integer> conteo = copiar(previo != null ? previo.conteo() : conteoCircuito.get(circuitoId));
        restar(conteo, transformadorAntes);
        sumar(conteo, transformadorDespues);
        EstadoOperativo anterior = previo != null ? previo.nuevo() : circuito(circuitoId).estado();
        return new CalculoCircuito(circuitoId, Collections.unmodifiableMap(conteo), anterior,
                reglas.masSevero(conteo.keySet()), desde, causaId, causaEmitidoEn);
    }

    /** Instala los resultados ya persistidos. Se llama después del commit. */
    public void aplicar(CalculoTransformador t, CalculoCircuito c) {
        dispositivos.putAll(t.dispositivos());
        conteoTransformador.put(t.transformadorId(), t.conteo());
        if (t.cambia()) {
            transformadores.put(t.transformadorId(), new Elemento(t.nuevo(), t.desde(), t.causaId(), t.causaEmitidoEn()));
        }
        if (c != null) {
            conteoCircuito.put(c.circuitoId(), c.conteo());
            if (c.cambia()) {
                circuitos.put(c.circuitoId(), new Elemento(c.nuevo(), c.desde(), c.causaId(), c.causaEmitidoEn()));
            }
        }
    }

    // ---- arranque ---------------------------------------------------------------------------------------------

    /** Reconstruye la caché desde {@code operacion.estado_actual}. */
    public synchronized void cargar() {
        reiniciar();
        List<EstadoRepository.FilaEstado> filas = repositorio.todos();
        Map<String, Instant> desdeTransformador = new HashMap<>();
        Map<String, Instant> desdeCircuito = new HashMap<>();
        for (EstadoRepository.FilaEstado f : filas) {
            switch (f.tipo()) {
                case EstadoRepository.DISPOSITIVO -> {
                    EstadoDispositivo d = EstadoDispositivo.reconstruir(EstadoOperativo.valueOf(f.estado()),
                            EstadoOperativo.valueOf(f.persistente()), f.desde(), reglas);
                    dispositivos.put(f.id(), d);
                    EstadoOperativo ef = reglas.efectivo(d);
                    String trafo = transformadorDe(f.id());
                    if (trafo != null && ef != EstadoOperativo.NORMAL) {
                        sumar(conteoTransformador.computeIfAbsent(trafo, k -> new EnumMap<>(EstadoOperativo.class)), ef);
                    }
                }
                case EstadoRepository.TRANSFORMADOR -> desdeTransformador.put(f.id(), f.desde());
                case EstadoRepository.CIRCUITO -> desdeCircuito.put(f.id(), f.desde());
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

    /** Vacía la caché (pruebas y recarga). */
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

    // ---- conteos ----------------------------------------------------------------------------------------------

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
