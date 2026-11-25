package co.edu.smartgrid.monolito.usuarios;

import co.edu.smartgrid.comun.usuarios.CargadorUsuarios;
import co.edu.smartgrid.comun.usuarios.UsuarioConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

/**
 * Carga inicial de usuarios desde {@code config/usuarios.csv} de comun: 30 operadores, un administrador y un analista,
 * con contraseñas de DESARROLLO (docs/monolito.md; no son para producción). Solo se crean los que faltan: la
 * contraseña de un usuario existente nunca se pisa; de los existentes solo se actualizan nombre y rol.
 */
@Component
@Order(2)
public class CargaUsuarios implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(CargaUsuarios.class);

    private final UsuarioRepository usuarios;
    private final PasswordEncoder encoder;

    public CargaUsuarios(UsuarioRepository usuarios, PasswordEncoder encoder) {
        this.usuarios = usuarios;
        this.encoder = encoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        Set<String> existentes = usuarios.ids();
        int nuevos = 0;
        for (UsuarioConfig u : CargadorUsuarios.usuarios()) {
            if (existentes.contains(u.usuarioId())) {
                usuarios.actualizarDatos(u.usuarioId(), u.nombre(), u.rol().name());
            } else {
                usuarios.insertar(u.usuarioId(), u.nombre(), u.rol().name(), encoder.encode(u.clave()));
                nuevos++;
            }
        }
        LOG.info("Usuarios: {} nuevos de {} configurados (contraseñas de desarrollo; no usar en producción)", nuevos,
                CargadorUsuarios.usuarios().size());
    }
}
