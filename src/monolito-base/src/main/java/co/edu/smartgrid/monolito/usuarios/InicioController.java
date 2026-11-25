package co.edu.smartgrid.monolito.usuarios;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Entrada: lleva a cada usuario a su pantalla según el rol. */
@Controller
public class InicioController {

    @GetMapping("/login")
    public String login() {
        return "login";
    }

    @GetMapping("/")
    public String inicio(Authentication autenticado) {
        boolean analista = autenticado.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .anyMatch(("ROLE_" + SeguridadConfig.ANALISTA)::equals);
        return "redirect:" + (analista ? "/consola/r7" : "/consola");
    }
}
