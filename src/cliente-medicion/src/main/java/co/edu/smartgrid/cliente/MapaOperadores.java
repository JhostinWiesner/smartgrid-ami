package co.edu.smartgrid.cliente;

import co.edu.smartgrid.comun.topologia.Topologia;
import co.edu.smartgrid.comun.usuarios.CargadorUsuarios;
import co.edu.smartgrid.comun.usuarios.OperadorConfig;
import co.edu.smartgrid.comun.usuarios.Rol;
import co.edu.smartgrid.comun.usuarios.UsuarioConfig;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Los operadores de {@code config/usuarios.csv} (con su clave de desarrollo), el circuito que tiene asignado cada uno
 * ({@code config/operadores.csv}) y la zona de ese circuito: con esto se decide si un elemento notificado pertenece a la
 * zona del operador.
 */
public final class MapaOperadores {

    /** Un operador que inicia sesión: usuario, clave, circuito asignado y su zona. */
    public record Operador(String usuario, String clave, String operadorId, String circuitoId, String zona) { }

    private final List<Operador> operadores;
    private final Map<String, String> circuitoDeTransformador = new HashMap<>();
    private final Map<String, String> zonaDeCircuito = new HashMap<>();

    public MapaOperadores(Topologia topologia, int maximo) {
        topologia.circuitos().forEach(c -> zonaDeCircuito.put(c.id(), c.zona()));
        topologia.transformadores().forEach(t -> circuitoDeTransformador.put(t.id(), t.circuitoId()));
        Map<String, OperadorConfig> porId = new HashMap<>();
        CargadorUsuarios.operadores().forEach(o -> porId.put(o.operadorId(), o));
        this.operadores = CargadorUsuarios.usuarios().stream()
                .filter(u -> u.rol() == Rol.OPERADOR && u.operadorId() != null)
                .map(u -> aOperador(u, porId.get(u.operadorId())))
                .limit(maximo)
                .toList();
    }

    private Operador aOperador(UsuarioConfig u, OperadorConfig o) {
        return new Operador(u.usuarioId(), u.clave(), u.operadorId(), o.circuitoId(), zonaDeCircuito.get(o.circuitoId()));
    }

    public List<Operador> operadores() {
        return operadores;
    }

    /** Circuito al que pertenece un elemento (el propio id si es un circuito); nulo si no se conoce. */
    public String circuitoDe(String tipoElemento, String elementoId) {
        return "CIRCUITO".equals(tipoElemento) ? elementoId : circuitoDeTransformador.get(elementoId);
    }

    public String zonaDeCircuito(String circuitoId) {
        return zonaDeCircuito.get(circuitoId);
    }

    /** Operadores asignados a un circuito. */
    public List<Operador> operadoresDe(String circuitoId) {
        return operadores.stream().filter(o -> o.circuitoId().equals(circuitoId)).toList();
    }
}
