package co.edu.smartgrid.monolito.usuarios;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import java.util.Set;
import java.util.stream.Collectors;

/** Datos de sesión para la barra común de las plantillas (sin dependencias extra de Thymeleaf). */
@ControllerAdvice
public class PlantillaAdvice {

    private static Set<String> roles(Authentication a) {
        return a == null ? Set.of() : a.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());
    }

    @ModelAttribute("usuario")
    public String usuario(Authentication a) {
        return a == null ? "" : a.getName();
    }

    @ModelAttribute("verConsola")
    public boolean verConsola(Authentication a) {
        Set<String> r = roles(a);
        return r.contains("ROLE_" + SeguridadConfig.OPERADOR) || r.contains("ROLE_" + SeguridadConfig.ADMINISTRADOR);
    }

    @ModelAttribute("verR7")
    public boolean verR7(Authentication a) {
        Set<String> r = roles(a);
        return r.contains("ROLE_" + SeguridadConfig.ANALISTA) || r.contains("ROLE_" + SeguridadConfig.ADMINISTRADOR);
    }

    @ModelAttribute("verAdmin")
    public boolean verAdmin(Authentication a) {
        return roles(a).contains("ROLE_" + SeguridadConfig.ADMINISTRADOR);
    }
}
