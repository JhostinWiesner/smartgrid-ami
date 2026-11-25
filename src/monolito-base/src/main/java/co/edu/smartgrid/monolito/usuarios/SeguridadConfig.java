package co.edu.smartgrid.monolito.usuarios;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

/**
 * Seguridad del COD (módulo Users): inicio de sesión por formulario con sesión (expira por inactividad, ver
 * {@code server.servlet.session.timeout}), BCrypt y roles fijos (ADR 0016).
 *
 * <ul>
 *   <li>Recepción ({@code POST /api/v1/datagramas/lote} y {@code POST /api/v1/reportes-campo}): sin sesión ni CSRF;
 *       los emisores no son usuarios humanos.</li>
 *   <li>OPERADOR: {@code /consola} y {@code /api/v1/estado} (solo sus circuitos, tomados de la sesión).</li>
 *   <li>ANALISTA_PERDIDAS: {@code /consola/r7}, lanzar el análisis ({@code POST /api/v1/analisis}; es el actor que
 *       estima el balance en R7 y el CU-10) y consultar sus resultados.</li>
 *   <li>ADMINISTRADOR: todo lo anterior, {@code /admin/**} y {@code /actuator}.</li>
 *   <li>HTTP Basic solo para scripts sobre {@code /api/**} (sin CSRF cuando se usa Basic).</li>
 * </ul>
 */
@Configuration
@EnableWebSecurity
public class SeguridadConfig {

    public static final String ADMINISTRADOR = "ADMINISTRADOR";
    public static final String OPERADOR = "OPERADOR";
    public static final String ANALISTA = "ANALISTA_PERDIDAS";

    @Bean
    public SecurityFilterChain filtros(HttpSecurity http) throws Exception {
        PathPatternRequestMatcher.Builder rutas = PathPatternRequestMatcher.withDefaults();
        RequestMatcher recepcion = new OrRequestMatcher(
                rutas.matcher(HttpMethod.POST, "/api/v1/datagramas/lote"),
                rutas.matcher(HttpMethod.POST, "/api/v1/reportes-campo"));
        RequestMatcher conBasic = request -> {
            String h = request.getHeader("Authorization");
            return h != null && h.regionMatches(true, 0, "Basic ", 0, 6);
        };
        HttpStatusEntryPoint sin401 = new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED);

        http
            .authorizeHttpRequests(a -> a
                .requestMatchers(recepcion).permitAll()
                .requestMatchers("/login", "/error", "/css/**", "/js/**", "/vendor/**").permitAll()
                .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                .requestMatchers("/actuator/**").hasRole(ADMINISTRADOR)
                .requestMatchers("/admin/**").hasRole(ADMINISTRADOR)
                .requestMatchers(HttpMethod.GET, "/consola", "/consola/").hasAnyRole(OPERADOR, ADMINISTRADOR)
                .requestMatchers("/consola/r7", "/consola/r7/**").hasAnyRole(ANALISTA, ADMINISTRADOR)
                .requestMatchers(HttpMethod.GET, "/api/v1/estado").hasAnyRole(OPERADOR, ADMINISTRADOR)
                .requestMatchers(HttpMethod.POST, "/api/v1/analisis").hasAnyRole(ANALISTA, ADMINISTRADOR)
                .requestMatchers(HttpMethod.GET, "/api/v1/analisis", "/api/v1/analisis/**")
                    .hasAnyRole(ANALISTA, ADMINISTRADOR)
                .anyRequest().authenticated())
            .formLogin(f -> f.loginPage("/login").defaultSuccessUrl("/", true).permitAll())
            .logout(l -> l.logoutUrl("/logout").logoutSuccessUrl("/login?salio").invalidateHttpSession(true)
                .deleteCookies("JSESSIONID"))
            .httpBasic(b -> b.authenticationEntryPoint(sin401))
            // /api/** responde 401 (sin desafío Basic: el navegador no debe abrir un diálogo); las páginas, al login
            .exceptionHandling(e -> e.defaultAuthenticationEntryPointFor(sin401, rutas.matcher("/api/**")))
            .csrf(c -> c.ignoringRequestMatchers(recepcion, conBasic))
            .sessionManagement(Customizer.withDefaults());
        return http.build();
    }
}
