package co.edu.smartgrid.monolito.consola;

import co.edu.smartgrid.monolito.usuarios.SeguridadConfig;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /api/v1/estado}: el estado de la red según la sesión. Un OPERADOR recibe solo los circuitos que tiene
 * asignados (tomados de la sesión: no hay parámetro {@code ?operador=}); el ADMINISTRADOR, toda la red.
 */
@RestController
public class EstadoController {

    private final EstadoService estado;
    private final CircuitosDelOperador circuitos;

    public EstadoController(EstadoService estado, CircuitosDelOperador circuitos) {
        this.estado = estado;
        this.circuitos = circuitos;
    }

    @GetMapping(path = "/api/v1/estado", produces = MediaType.APPLICATION_JSON_VALUE)
    public VistaEstado estado(Authentication autenticado) {
        if (esAdministrador(autenticado)) {
            return estado.red(autenticado.getName());
        }
        return estado.circuitos(autenticado.getName(), circuitos.de(autenticado.getName()));
    }

    static boolean esAdministrador(Authentication a) {
        return a.getAuthorities().stream()
                .anyMatch(g -> g.getAuthority().equals("ROLE_" + SeguridadConfig.ADMINISTRADOR));
    }
}
