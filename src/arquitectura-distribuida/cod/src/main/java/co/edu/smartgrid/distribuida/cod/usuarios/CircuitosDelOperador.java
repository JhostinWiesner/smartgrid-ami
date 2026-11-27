package co.edu.smartgrid.distribuida.cod.usuarios;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class CircuitosDelOperador {

    private final AsignacionRepository asignaciones;
    private final Map<String, List<String>> porUsuario = new ConcurrentHashMap<>();

    public CircuitosDelOperador(AsignacionRepository asignaciones) {
        this.asignaciones = asignaciones;
    }

    public List<String> de(String usuarioId) {
        return porUsuario.computeIfAbsent(usuarioId, asignaciones::circuitosDeUsuario);
    }

    public void invalidar() {
        porUsuario.clear();
    }
}
