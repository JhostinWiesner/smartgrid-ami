package co.edu.smartgrid.monolito.usuarios;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/** Contraseñas con BCrypt; el costo es configurable ({@code smartgrid.seguridad.bcrypt-costo}). */
@Configuration
public class ConfiguracionClaves {

    @Bean
    public PasswordEncoder passwordEncoder(@Value("${smartgrid.seguridad.bcrypt-costo:10}") int costo) {
        return new BCryptPasswordEncoder(costo);
    }
}
