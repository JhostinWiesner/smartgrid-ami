package co.edu.smartgrid.monolito.consola;

import co.edu.smartgrid.monolito.persistencia.AsignacionRepository;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Circuitos asignados al operador de cada sesión, en memoria: el polling de 30 consolas cada segundo no debe consultar la
 * base. El administrador invalida la caché al cambiar asignaciones o usuarios.
 */
@Component
public class CircuitosDelOperador {

    private final AsignacionRepository asignaciones;
    private final Map<String, List<String>> porUsuario = new ConcurrentHashMap<>();

    public CircuitosDelOperador(AsignacionRepository asignaciones) {
        this.asignaciones = asignaciones;
    }

    /** Circuitos del usuario de sesión (vacío si no es un operador con asignaciones). */
    public List<String> de(String usuarioId) {
        return porUsuario.computeIfAbsent(usuarioId, asignaciones::circuitosDeUsuario);
    }

    public void invalidar() {
        porUsuario.clear();
    }
}
