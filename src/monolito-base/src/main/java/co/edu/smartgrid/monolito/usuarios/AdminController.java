package co.edu.smartgrid.monolito.usuarios;

import co.edu.smartgrid.comun.usuarios.Rol;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Administración mínima (solo ADMINISTRADOR): usuarios y asignaciones de operadores a circuitos. */
@Controller
public class AdminController {

    private final UsuarioAdminService servicio;

    public AdminController(UsuarioAdminService servicio) {
        this.servicio = servicio;
    }

    @GetMapping("/admin/usuarios")
    public String usuarios(Model model) {
        model.addAttribute("usuarios", servicio.listar());
        model.addAttribute("roles", Rol.values());
        model.addAttribute("operadoresLibres", servicio.operadoresSinUsuario());
        return "admin/usuarios";
    }

    @PostMapping("/admin/usuarios")
    public String crear(@RequestParam String usuarioId, @RequestParam String nombre, @RequestParam String rol,
                        @RequestParam String clave, @RequestParam(required = false) String operadorId,
                        RedirectAttributes redirect) {
        return accion(redirect, "Usuario " + usuarioId + " creado", "/admin/usuarios",
                () -> servicio.crear(usuarioId, nombre, rol, clave, operadorId));
    }

    @PostMapping("/admin/usuarios/{usuarioId}/activo")
    public String activo(@PathVariable String usuarioId, @RequestParam boolean activo, Authentication autenticado,
                         RedirectAttributes redirect) {
        return accion(redirect, "Usuario " + usuarioId + (activo ? " activado" : " desactivado"), "/admin/usuarios",
                () -> servicio.cambiarActivo(usuarioId, activo, autenticado.getName()));
    }

    @PostMapping("/admin/usuarios/{usuarioId}/clave")
    public String clave(@PathVariable String usuarioId, @RequestParam String clave, RedirectAttributes redirect) {
        return accion(redirect, "Contraseña de " + usuarioId + " actualizada", "/admin/usuarios",
                () -> servicio.cambiarClave(usuarioId, clave));
    }

    @GetMapping("/admin/asignaciones")
    public String asignaciones(Model model) {
        model.addAttribute("operadores", servicio.operadores());
        model.addAttribute("circuitos", servicio.circuitos());
        return "admin/asignaciones";
    }

    @PostMapping("/admin/asignaciones")
    public String asignar(@RequestParam String operadorId, @RequestParam String circuitoId, RedirectAttributes redirect) {
        return accion(redirect, operadorId + " asignado a " + circuitoId, "/admin/asignaciones",
                () -> servicio.asignar(operadorId, circuitoId));
    }

    @PostMapping("/admin/asignaciones/eliminar")
    public String quitar(@RequestParam String operadorId, @RequestParam String circuitoId, RedirectAttributes redirect) {
        return accion(redirect, operadorId + " ya no tiene " + circuitoId, "/admin/asignaciones",
                () -> servicio.quitar(operadorId, circuitoId));
    }

    private static String accion(RedirectAttributes redirect, String exito, String destino, Runnable operacion) {
        try {
            operacion.run();
            redirect.addFlashAttribute("mensaje", exito);
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:" + destino;
    }
}
