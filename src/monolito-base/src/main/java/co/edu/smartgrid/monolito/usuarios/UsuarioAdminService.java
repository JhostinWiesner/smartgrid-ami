package co.edu.smartgrid.monolito.usuarios;

import co.edu.smartgrid.comun.usuarios.Rol;
import co.edu.smartgrid.monolito.consola.CircuitosDelOperador;
import co.edu.smartgrid.monolito.persistencia.AsignacionRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.regex.Pattern;

/** CRUD mínimo del administrador: usuarios y asignaciones de operadores a circuitos. */
@Service
public class UsuarioAdminService {

    private static final Pattern ID_VALIDO = Pattern.compile("[a-z0-9._-]{3,30}");
    private static final int CLAVE_MINIMA = 8;

    private final UsuarioRepository usuarios;
    private final AsignacionRepository asignaciones;
    private final PasswordEncoder encoder;
    private final CircuitosDelOperador circuitosCache;

    public UsuarioAdminService(UsuarioRepository usuarios, AsignacionRepository asignaciones, PasswordEncoder encoder,
                               CircuitosDelOperador circuitosCache) {
        this.usuarios = usuarios;
        this.asignaciones = asignaciones;
        this.encoder = encoder;
        this.circuitosCache = circuitosCache;
    }

    public List<UsuarioRepository.Fila> listar() {
        return usuarios.listar();
    }

    /**
     * Crea un usuario. Si es OPERADOR y se indica {@code operadorId}, lo enlaza con ese operador del catálogo (que no
     * debe tener ya un usuario).
     *
     * @throws IllegalArgumentException con un mensaje para mostrar al administrador
     */
    @Transactional
    public void crear(String usuarioId, String nombre, String rol, String clave, String operadorId) {
        if (usuarioId == null || !ID_VALIDO.matcher(usuarioId).matches()) {
            throw new IllegalArgumentException("El usuario debe tener de 3 a 30 caracteres: minúsculas, dígitos, . _ -");
        }
        if (nombre == null || nombre.isBlank()) {
            throw new IllegalArgumentException("El nombre es obligatorio");
        }
        Rol r = rolDe(rol);
        validarClave(clave);
        if (usuarios.buscar(usuarioId).isPresent()) {
            throw new IllegalArgumentException("Ya existe el usuario " + usuarioId);
        }
        boolean enlazar = operadorId != null && !operadorId.isBlank();
        if (enlazar) {
            if (r != Rol.OPERADOR) {
                throw new IllegalArgumentException("Solo un usuario con rol OPERADOR se enlaza con un operador");
            }
            if (!asignaciones.operadoresSinUsuario().contains(operadorId)) {
                throw new IllegalArgumentException("El operador " + operadorId + " no existe o ya tiene usuario");
            }
        }
        usuarios.insertar(usuarioId, nombre.trim(), r.name(), encoder.encode(clave));
        if (enlazar) {
            asignaciones.vincularUsuario(operadorId, usuarioId);
            circuitosCache.invalidar();
        }
    }

    /** Activa o desactiva un usuario. Un administrador no puede desactivarse a sí mismo (quedaría sin acceso). */
    public void cambiarActivo(String usuarioId, boolean activo, String usuarioActual) {
        if (!activo && usuarioId.equals(usuarioActual)) {
            throw new IllegalArgumentException("No puede desactivar su propio usuario");
        }
        existente(usuarioId);
        usuarios.actualizarActivo(usuarioId, activo);
    }

    public void cambiarClave(String usuarioId, String clave) {
        validarClave(clave);
        existente(usuarioId);
        usuarios.actualizarClave(usuarioId, encoder.encode(clave));
    }

    public List<AsignacionRepository.OperadorConCircuitos> operadores() {
        return asignaciones.operadores();
    }

    public List<String> circuitos() {
        return asignaciones.circuitos();
    }

    public List<String> operadoresSinUsuario() {
        return asignaciones.operadoresSinUsuario();
    }

    public void asignar(String operadorId, String circuitoId) {
        validarAsignacion(operadorId, circuitoId);
        asignaciones.asignar(operadorId, circuitoId);
        circuitosCache.invalidar();
    }

    public void quitar(String operadorId, String circuitoId) {
        validarAsignacion(operadorId, circuitoId);
        asignaciones.quitar(operadorId, circuitoId);
        circuitosCache.invalidar();
    }

    private void validarAsignacion(String operadorId, String circuitoId) {
        if (!asignaciones.existeOperador(operadorId)) {
            throw new IllegalArgumentException("Operador inexistente: " + operadorId);
        }
        if (!asignaciones.existeCircuito(circuitoId)) {
            throw new IllegalArgumentException("Circuito inexistente: " + circuitoId);
        }
    }

    private void existente(String usuarioId) {
        if (usuarios.buscar(usuarioId).isEmpty()) {
            throw new IllegalArgumentException("Usuario inexistente: " + usuarioId);
        }
    }

    private static Rol rolDe(String rol) {
        try {
            return Rol.valueOf(rol);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Rol no válido: " + rol);
        }
    }

    private static void validarClave(String clave) {
        if (clave == null || clave.length() < CLAVE_MINIMA) {
            throw new IllegalArgumentException("La contraseña debe tener al menos " + CLAVE_MINIMA + " caracteres");
        }
    }
}
