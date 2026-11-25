package co.edu.smartgrid.monolito;

import co.edu.smartgrid.monolito.persistencia.AsignacionRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** CRUD mínimo del administrador: usuarios y asignaciones. */
@AutoConfigureMockMvc
class AdminTest extends PruebaConBd {

    @Autowired
    MockMvc mvc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    AsignacionRepository asignaciones;

    @AfterEach
    void limpiar() {
        restaurarCargaInicial();
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor admin() {
        return user("admin").roles("ADMINISTRADOR");
    }

    private ResultActions crear(String id, String nombre, String rol, String clave, String operador) throws Exception {
        return mvc.perform(post("/admin/usuarios").with(admin()).with(csrf()).param("usuarioId", id)
                .param("nombre", nombre).param("rol", rol).param("clave", clave).param("operadorId", operador));
    }

    private boolean puedeEntrar(String usuario, String clave) throws Exception {
        return "/".equals(mvc.perform(formLogin("/login").user(usuario).password(clave)).andReturn().getResponse()
                .getRedirectedUrl());
    }

    @Test
    void elAdministradorVeLosUsuarios() throws Exception {
        mvc.perform(get("/admin/usuarios").with(admin())).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("op01")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("analista")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("ANALISTA_PERDIDAS")));
    }

    @Test
    void crearUnUsuarioLoGuardaConBcryptYPermiteIniciarSesion() throws Exception {
        crear("ana.perez", "Ana Pérez", "ANALISTA_PERDIDAS", "clave-segura-1", "")
                .andExpect(redirectedUrl("/admin/usuarios")).andExpect(flash().attributeExists("mensaje"));
        String hash = jdbc.queryForObject("SELECT hash_clave FROM organizacion.usuario WHERE usuario_id = 'ana.perez'",
                String.class);
        assertThat(hash).startsWith("$2").doesNotContain("clave-segura-1");
        assertThat(encoder.matches("clave-segura-1", hash)).isTrue();
        assertThat(puedeEntrar("ana.perez", "clave-segura-1")).isTrue();
    }

    @Test
    void crearUnOperadorLoEnlazaConUnOperadorLibre() throws Exception {
        jdbc.update("UPDATE catalogo.operador SET usuario_id = NULL WHERE operador_id = 'OP-30'");
        jdbc.update("DELETE FROM organizacion.usuario WHERE usuario_id = 'op30'");
        crear("nuevo30", "Nuevo 30", "OPERADOR", "clave-segura-2", "OP-30").andExpect(flash().attributeExists("mensaje"));
        assertThat(jdbc.queryForObject("SELECT usuario_id FROM catalogo.operador WHERE operador_id = 'OP-30'",
                String.class)).isEqualTo("nuevo30");
        assertThat(asignaciones.circuitosDeUsuario("nuevo30")).containsExactly("MT-04");
    }

    @Test
    void sePrecisanDatosValidos() throws Exception {
        crear("ab", "x", "OPERADOR", "clave-segura-3", "").andExpect(flash().attributeExists("error"));          // id corto
        crear("op01", "Duplicado", "OPERADOR", "clave-segura-3", "").andExpect(flash().attribute("error",
                "Ya existe el usuario op01"));
        crear("otro.usuario", "x", "OPERADOR", "corta", "").andExpect(flash().attributeExists("error"));          // clave
        crear("otro.usuario", "x", "SUPERUSUARIO", "clave-segura-3", "").andExpect(flash().attributeExists("error"));
        crear("otro.usuario", "x", "ADMINISTRADOR", "clave-segura-3", "OP-01").andExpect(flash().attributeExists("error"));
        crear("otro.usuario", "x", "OPERADOR", "clave-segura-3", "OP-01").andExpect(flash().attributeExists("error")); // ya enlazado
        assertThat(contar("organizacion.usuario")).isEqualTo(32);
    }

    @Test
    void desactivarUnUsuarioLeImpideEntrarYActivarloLoRestablece() throws Exception {
        assertThat(puedeEntrar("op03", "op03-dev")).isTrue();
        mvc.perform(post("/admin/usuarios/op03/activo").with(admin()).with(csrf()).param("activo", "false"))
                .andExpect(redirectedUrl("/admin/usuarios"));
        assertThat(puedeEntrar("op03", "op03-dev")).isFalse();
        mvc.perform(post("/admin/usuarios/op03/activo").with(admin()).with(csrf()).param("activo", "true"));
        assertThat(puedeEntrar("op03", "op03-dev")).isTrue();
    }

    @Test
    void elAdministradorNoPuedeDesactivarseASiMismo() throws Exception {
        mvc.perform(post("/admin/usuarios/admin/activo").with(admin()).with(csrf()).param("activo", "false"))
                .andExpect(flash().attribute("error", "No puede desactivar su propio usuario"));
        assertThat(jdbc.queryForObject("SELECT activo FROM organizacion.usuario WHERE usuario_id = 'admin'",
                Boolean.class)).isTrue();
    }

    @Test
    void cambiarLaContrasenaInvalidaLaAnterior() throws Exception {
        mvc.perform(post("/admin/usuarios/op04/clave").with(admin()).with(csrf()).param("clave", "nueva-clave-1"))
                .andExpect(flash().attributeExists("mensaje"));
        assertThat(puedeEntrar("op04", "nueva-clave-1")).isTrue();
        assertThat(puedeEntrar("op04", "op04-dev")).isFalse();
        mvc.perform(post("/admin/usuarios/op04/clave").with(admin()).with(csrf()).param("clave", "corta"))
                .andExpect(flash().attributeExists("error"));
    }

    @Test
    void asignarYQuitarCircuitosCambiaLoQueVeElOperador() throws Exception {
        assertThat(asignaciones.circuitosDeUsuario("op01")).containsExactly("MT-01");
        mvc.perform(post("/admin/asignaciones").with(admin()).with(csrf()).param("operadorId", "OP-01")
                .param("circuitoId", "MT-02")).andExpect(redirectedUrl("/admin/asignaciones"));
        assertThat(asignaciones.circuitosDeUsuario("op01")).containsExactly("MT-01", "MT-02");
        mvc.perform(post("/admin/asignaciones/eliminar").with(admin()).with(csrf()).param("operadorId", "OP-01")
                .param("circuitoId", "MT-01"));
        assertThat(asignaciones.circuitosDeUsuario("op01")).containsExactly("MT-02");
        mvc.perform(post("/admin/asignaciones").with(admin()).with(csrf()).param("operadorId", "OP-99")
                .param("circuitoId", "MT-02")).andExpect(flash().attributeExists("error"));
        mvc.perform(get("/admin/asignaciones").with(admin())).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("OP-01")));
    }

    @Test
    void unNoAdministradorNoPuedeAdministrar() throws Exception {
        mvc.perform(post("/admin/usuarios").with(user("op01").roles("OPERADOR")).with(csrf()).param("usuarioId", "x"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/admin/asignaciones").with(user("analista").roles("ANALISTA_PERDIDAS")).with(csrf()))
                .andExpect(status().isForbidden());
        assertThat(contar("organizacion.usuario")).isEqualTo(32);
    }
}
