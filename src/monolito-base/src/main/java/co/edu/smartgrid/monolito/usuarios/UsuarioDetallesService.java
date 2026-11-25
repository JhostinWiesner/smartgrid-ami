package co.edu.smartgrid.monolito.usuarios;

import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/** Autenticación contra {@code organizacion.usuario}. Un usuario inactivo no puede iniciar sesión. */
@Service
public class UsuarioDetallesService implements UserDetailsService {

    private final UsuarioRepository usuarios;

    public UsuarioDetallesService(UsuarioRepository usuarios) {
        this.usuarios = usuarios;
    }

    @Override
    public UserDetails loadUserByUsername(String usuarioId) throws UsernameNotFoundException {
        UsuarioRepository.Fila u = usuarios.buscar(usuarioId)
                .orElseThrow(() -> new UsernameNotFoundException("Usuario inexistente: " + usuarioId));
        return User.withUsername(u.usuarioId()).password(u.hashClave()).roles(u.rol()).disabled(!u.activo()).build();
    }
}
