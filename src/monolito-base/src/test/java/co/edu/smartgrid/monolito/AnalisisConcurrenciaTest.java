package co.edu.smartgrid.monolito;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Una segunda corrida simultánea da 409 (el análisis solo admite una ejecución a la vez). */
@AutoConfigureMockMvc
@TestPropertySource(properties = "smartgrid.analitica.retardo-inicial-ms=1500")
class AnalisisConcurrenciaTest extends PruebaConBd {

    @Autowired
    MockMvc mvc;

    @AfterEach
    void limpiar() throws Exception {
        Thread.sleep(2500);       // deja terminar la corrida antes de limpiar
        jdbc.update("DELETE FROM analitica.ejecucion");
    }

    @Test
    void unaSegundaCorridaSimultaneaDa409() throws Exception {
        var admin = user("admin").roles("ADMINISTRADOR");
        assertThat(mvc.perform(post("/api/v1/analisis").with(admin).with(csrf())).andReturn().getResponse().getStatus())
                .isEqualTo(202);
        var segunda = mvc.perform(post("/api/v1/analisis").with(admin).with(csrf())).andReturn().getResponse();
        assertThat(segunda.getStatus()).isEqualTo(409);
        assertThat(segunda.getContentAsString()).contains("en curso");
        assertThat(contar("analitica.ejecucion")).isEqualTo(1);
    }
}
