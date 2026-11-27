package co.edu.smartgrid.distribuida.cod.usuarios;

import co.edu.smartgrid.comun.usuarios.CargadorUsuarios;
import co.edu.smartgrid.comun.usuarios.UsuarioConfig;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

@Component
@Order(2)
public class CargaUsuarios implements ApplicationRunner {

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
        for (UsuarioConfig u : CargadorUsuarios.usuarios()) {
            if (existentes.contains(u.usuarioId())) {
                usuarios.actualizarDatos(u.usuarioId(), u.nombre(), u.rol().name());
            } else {
                usuarios.insertar(u.usuarioId(), u.nombre(), u.rol().name(), encoder.encode(u.clave()));
            }
        }
    }
}
