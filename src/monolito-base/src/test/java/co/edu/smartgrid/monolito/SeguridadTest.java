package co.edu.smartgrid.monolito;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.web.ServerProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Duration;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Reglas de acceso: la recepción no exige sesión; OPERADOR, ANALISTA_PERDIDAS y ADMINISTRADOR ven cada uno lo suyo.
 * Los endpoints de negocio se van agregando en commits posteriores: aquí «permitido» significa que la seguridad deja
 * pasar la petición (el resultado puede ser 404 mientras no exista el controlador, o 200 cuando exista).
 */
@AutoConfigureMockMvc
class SeguridadTest extends PruebaConBd {

    @Autowired
    MockMvc mvc;
    @Autowired
    ServerProperties servidor;

    @AfterEach
    void limpiar() {
        restaurarCargaInicial();
    }

    private static boolean pasaLaSeguridad(MockHttpServletResponse r) {
        int s = r.getStatus();
        boolean aLogin = s >= 300 && s < 400 && String.valueOf(r.getRedirectedUrl()).endsWith("/login");
        return s != 401 && s != 403 && !aLogin;
    }

    private MockHttpServletResponse ejecutar(MockHttpServletRequestBuilder req) throws Exception {
        return mvc.perform(req).andReturn().getResponse();
    }

    private static String basic(String usuario, String clave) {
        return "Basic " + Base64.getEncoder().encodeToString((usuario + ":" + clave).getBytes());
    }

    // ---- anónimos ---------------------------------------------------------------------------------------------

    @Test
    void sinSesionLasPaginasLlevanAlLoginYLaApiResponde401() throws Exception {
        // un navegador envía Accept: text/html; sin él (scripts) Spring responde 401 en vez de redirigir
        mvc.perform(get("/consola").accept(MediaType.TEXT_HTML)).andExpect(status().isFound()).andExpect(redirectedUrl("http://localhost/login"));
        mvc.perform(get("/consola/r7").accept(MediaType.TEXT_HTML)).andExpect(status().isFound()).andExpect(redirectedUrl("http://localhost/login"));
        mvc.perform(get("/admin/usuarios").accept(MediaType.TEXT_HTML)).andExpect(status().isFound());
        mvc.perform(get("/api/v1/estado")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/analisis")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/analisis").with(csrf())).andExpect(status().isUnauthorized());
    }

    @Test
    void laPaginaDeLoginYLaSaludSonPublicas() throws Exception {
        mvc.perform(get("/login")).andExpect(status().isOk());
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get("/css/base.css")).andExpect(status().isOk());
    }

    @ParameterizedTest
    @CsvSource({"/api/v1/datagramas/lote", "/api/v1/reportes-campo"})
    void losEndpointsDeRecepcionFuncionanSinSesionNiCsrf(String ruta) throws Exception {
        MockHttpServletResponse r = ejecutar(post(ruta).contentType(MediaType.APPLICATION_JSON).content("{}"));
        assertThat(pasaLaSeguridad(r)).as("%s sin sesión → %d", ruta, r.getStatus()).isTrue();
    }

    @Test
    void soloLaRecepcionPorPostEstaAbiertaSinSesion() throws Exception {
        // GET sobre la misma ruta no está abierto
        MockHttpServletResponse r = ejecutar(get("/api/v1/datagramas/lote"));
        assertThat(pasaLaSeguridad(r)).isFalse();
    }

    // ---- matriz de roles --------------------------------------------------------------------------------------

    @ParameterizedTest(name = "{0} {1} {2} → permitido={3}")
    @CsvSource({
            // OPERADOR: consola y estado; nada más
            "OPERADOR,GET,/consola,true",
            "OPERADOR,GET,/api/v1/estado,true",
            "OPERADOR,GET,/consola/r7,false",
            "OPERADOR,GET,/api/v1/analisis,false",
            "OPERADOR,GET,/api/v1/analisis/00000000-0000-0000-0000-000000000000/balance,false",
            "OPERADOR,POST,/api/v1/analisis,false",
            "OPERADOR,GET,/admin/usuarios,false",
            "OPERADOR,GET,/actuator/metrics,false",
            // ANALISTA_PERDIDAS: R7, lanzar el análisis y sus resultados
            "ANALISTA_PERDIDAS,GET,/consola/r7,true",
            "ANALISTA_PERDIDAS,GET,/api/v1/analisis,true",
            "ANALISTA_PERDIDAS,GET,/api/v1/analisis/00000000-0000-0000-0000-000000000000/criticos,true",
            "ANALISTA_PERDIDAS,GET,/consola,false",
            "ANALISTA_PERDIDAS,GET,/api/v1/estado,false",
            "ANALISTA_PERDIDAS,POST,/api/v1/analisis,true",
            "ANALISTA_PERDIDAS,GET,/admin/asignaciones,false",
            // ADMINISTRADOR: todo
            "ADMINISTRADOR,GET,/consola,true",
            "ADMINISTRADOR,GET,/api/v1/estado,true",
            "ADMINISTRADOR,GET,/consola/r7,true",
            "ADMINISTRADOR,GET,/api/v1/analisis,true",
            "ADMINISTRADOR,POST,/api/v1/analisis,true",
            "ADMINISTRADOR,GET,/admin/usuarios,true",
            "ADMINISTRADOR,GET,/admin/asignaciones,true",
            "ADMINISTRADOR,GET,/actuator/metrics,true"})
    void matrizDeRoles(String rol, String metodo, String ruta, boolean permitido) throws Exception {
        MockHttpServletRequestBuilder req = request(HttpMethod.valueOf(metodo), ruta).with(user("u").roles(rol));
        if (metodo.equals("POST")) {
            req = req.with(csrf());
        }
        MockHttpServletResponse r = ejecutar(req);
        assertThat(pasaLaSeguridad(r)).as("%s %s %s → %d", rol, metodo, ruta, r.getStatus()).isEqualTo(permitido);
    }

    // ---- HTTP Basic para scripts ----------------------------------------------------------------------------

    @Test
    void httpBasicSirveParaScriptsSobreLaApi() throws Exception {
        assertThat(pasaLaSeguridad(ejecutar(get("/api/v1/estado").header("Authorization", basic("op01", "op01-dev")))))
                .isTrue();
        assertThat(ejecutar(get("/api/v1/estado").header("Authorization", basic("op01", "mala"))).getStatus())
                .isEqualTo(401);
        // sin token CSRF cuando se usa Basic: el administrador puede lanzar el análisis desde un script
        assertThat(pasaLaSeguridad(ejecutar(post("/api/v1/analisis").header("Authorization", basic("admin", "admin-dev")))))
                .isTrue();
        // el analista también puede lanzarlo (es quien estima el balance); el operador no
        assertThat(pasaLaSeguridad(ejecutar(post("/api/v1/analisis").header("Authorization",
                basic("analista", "analista-dev"))))).isTrue();
        assertThat(ejecutar(post("/api/v1/analisis").header("Authorization", basic("op01", "op01-dev"))).getStatus())
                .isEqualTo(403);
    }

    @Test
    void conSesionDeNavegadorUnPostSinCsrfSeRechaza() throws Exception {
        assertThat(ejecutar(post("/api/v1/analisis").with(user("admin").roles("ADMINISTRADOR"))).getStatus())
                .isEqualTo(403);
    }

    // ---- inicio de sesión real ----------------------------------------------------------------------------------

    @Test
    void cadaRolEntraConSuContrasenaYVaASuPantalla() throws Exception {
        for (String[] caso : new String[][] {{"op01", "op01-dev", "/consola"}, {"analista", "analista-dev", "/consola/r7"},
                {"admin", "admin-dev", "/consola"}}) {
            MockHttpSession sesion = (MockHttpSession) mvc.perform(formLogin("/login").user(caso[0]).password(caso[1]))
                    .andExpect(status().isFound()).andExpect(redirectedUrl("/")).andReturn().getRequest().getSession();
            mvc.perform(get("/").session(sesion)).andExpect(status().isFound()).andExpect(redirectedUrl(caso[2]));
        }
    }

    @Test
    void unaContrasenaIncorrectaOUnUsuarioInactivoNoEntran() throws Exception {
        mvc.perform(formLogin("/login").user("op01").password("mala")).andExpect(redirectedUrl("/login?error"));
        mvc.perform(formLogin("/login").user("noexiste").password("x")).andExpect(redirectedUrl("/login?error"));
        jdbc.update("UPDATE organizacion.usuario SET activo = false WHERE usuario_id = 'op02'");
        mvc.perform(formLogin("/login").user("op02").password("op02-dev")).andExpect(redirectedUrl("/login?error"));
    }

    @Test
    void cerrarSesionInvalidaLaSesion() throws Exception {
        MockHttpSession sesion = (MockHttpSession) mvc.perform(formLogin("/login").user("op01").password("op01-dev"))
                .andReturn().getRequest().getSession();
        assertThat(pasaLaSeguridad(ejecutar(get("/api/v1/estado").session(sesion)))).isTrue();
        mvc.perform(post("/logout").session(sesion).with(csrf()).accept(MediaType.TEXT_HTML)).andExpect(redirectedUrl("/login?salio"));
        assertThat(ejecutar(get("/api/v1/estado").session(sesion)).getStatus()).isEqualTo(401);
    }

    @Test
    void laSesionExpiraPorInactividadSegunLaConfiguracion() {
        assertThat(servidor.getServlet().getSession().getTimeout()).isEqualTo(Duration.ofMinutes(30));
    }
}
