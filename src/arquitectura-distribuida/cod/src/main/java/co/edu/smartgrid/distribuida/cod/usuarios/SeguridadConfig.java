package co.edu.smartgrid.distribuida.cod.usuarios;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

@Configuration
@EnableWebSecurity
public class SeguridadConfig {

    public static final String ADMINISTRADOR = "ADMINISTRADOR";
    public static final String OPERADOR = "OPERADOR";
    public static final String ANALISTA = "ANALISTA_PERDIDAS";

    @Bean
    public SecurityFilterChain filtros(HttpSecurity http) throws Exception {
        PathPatternRequestMatcher.Builder rutas = PathPatternRequestMatcher.withDefaults();
        var conBasic = (org.springframework.security.web.util.matcher.RequestMatcher) request -> {
            String h = request.getHeader("Authorization");
            return h != null && h.regionMatches(true, 0, "Basic ", 0, 6);
        };
        HttpStatusEntryPoint sin401 = new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED);

        http
            .authorizeHttpRequests(a -> a
                .requestMatchers("/login", "/error", "/css/**", "/js/**", "/vendor/**").permitAll()
                .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                .requestMatchers("/actuator/**").hasRole(ADMINISTRADOR)
                .requestMatchers("/admin/**").hasRole(ADMINISTRADOR)
                .requestMatchers("/consola/r7", "/consola/r7/**").hasAnyRole(ANALISTA, ADMINISTRADOR)
                .requestMatchers(HttpMethod.POST, "/api/v1/analisis").hasAnyRole(ANALISTA, ADMINISTRADOR)
                .requestMatchers(HttpMethod.GET, "/api/v1/analisis", "/api/v1/analisis/**")
                    .hasAnyRole(ANALISTA, ADMINISTRADOR)
                .requestMatchers(HttpMethod.GET, "/consola", "/consola/").hasAnyRole(OPERADOR, ADMINISTRADOR)
                .requestMatchers(HttpMethod.GET, "/api/v1/estado", "/api/v1/estado/stream")
                    .hasAnyRole(OPERADOR, ADMINISTRADOR)
                .anyRequest().authenticated())
            .formLogin(f -> f.loginPage("/login").defaultSuccessUrl("/", true).permitAll())
            .logout(l -> l.logoutUrl("/logout").logoutSuccessUrl("/login?salio").invalidateHttpSession(true)
                .deleteCookies("JSESSIONID"))
            .httpBasic(b -> b.authenticationEntryPoint(sin401))
            .exceptionHandling(e -> e.defaultAuthenticationEntryPointFor(sin401, rutas.matcher("/api/**")))
            .csrf(c -> c.ignoringRequestMatchers(conBasic))
            .sessionManagement(Customizer.withDefaults());
        return http.build();
    }
}
