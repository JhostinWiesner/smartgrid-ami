package co.edu.smartgrid.distribuida.cod;

import co.edu.smartgrid.distribuida.cod.usuarios.CircuitosDelOperador;
import co.edu.smartgrid.distribuida.cod.usuarios.SeguridadConfig;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Endpoints de estado de la consola COD: snapshot JSON ({@code GET /api/v1/estado}) y stream SSE en tiempo real
 * ({@code GET /api/v1/estado/stream}) filtrado por los circuitos asignados a la sesión.
 */
@RestController
public class EstadoController {

    private final CodNetworkState state;
    private final CircuitosDelOperador circuitos;
    private final SseEmitterManager sseManager;

    public EstadoController(CodNetworkState state, CircuitosDelOperador circuitos, SseEmitterManager sseManager) {
        this.state = state;
        this.circuitos = circuitos;
        this.sseManager = sseManager;
    }

    @GetMapping(path = "/api/v1/estado", produces = MediaType.APPLICATION_JSON_VALUE)
    public VistaEstado estado(Authentication autenticado) {
        if (esAdministrador(autenticado)) {
            return state.red(autenticado.getName());
        }
        return state.circuitos(autenticado.getName(), circuitos.de(autenticado.getName()));
    }

    @GetMapping(path = "/api/v1/estado/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(Authentication autenticado) {
        boolean admin = esAdministrador(autenticado);
        var lista = admin ? java.util.List.<String>of() : circuitos.de(autenticado.getName());
        return sseManager.register(autenticado.getName(), admin, lista);
    }

    public static boolean esAdministrador(Authentication a) {
        return a.getAuthorities().stream()
                .anyMatch(g -> g.getAuthority().equals("ROLE_" + SeguridadConfig.ADMINISTRADOR));
    }
}
