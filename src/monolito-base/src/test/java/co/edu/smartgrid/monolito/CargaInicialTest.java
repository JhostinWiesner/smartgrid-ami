package co.edu.smartgrid.monolito;

import co.edu.smartgrid.monolito.persistencia.CargaCatalogo;
import co.edu.smartgrid.monolito.usuarios.CargaUsuarios;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** Carga inicial al arrancar: catálogo desde data/ y config/operadores.csv, y usuarios de config/usuarios.csv. */
class CargaInicialTest extends PruebaConBd {

    @Autowired
    CargaCatalogo cargaCatalogo;
    @Autowired
    CargaUsuarios cargaUsuarios;
    @Autowired
    PasswordEncoder encoder;

    @BeforeEach
    void restaurar() {
        // otras pruebas de esta clase modifican filas: se vuelve a la carga inicial
        jdbc.update("DELETE FROM catalogo.asignacion");
        jdbc.update("DELETE FROM catalogo.operador");
        jdbc.update("DELETE FROM organizacion.usuario");
        recargar();
    }

    private void recargar() {
        var args = new DefaultApplicationArguments();
        cargaCatalogo.run(args);
        cargaUsuarios.run(args);
    }

    @Test
    void elCatalogoQuedaCargadoDesdeLosCsv() {
        assertThat(contar("catalogo.circuito")).isEqualTo(4);
        assertThat(contar("catalogo.transformador")).isEqualTo(80);
        assertThat(contar("catalogo.dispositivo")).isEqualTo(720);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM catalogo.dispositivo WHERE tipo = 'MACROMEDIDOR'",
                Long.class)).isEqualTo(80);
        Map<String, Object> t = jdbc.queryForMap("SELECT * FROM catalogo.transformador WHERE transformador_id = 'T-101'");
        assertThat(t.get("macromedidor_id")).isEqualTo("MACRO-T-101");
        assertThat((Double) t.get("latitud")).isEqualTo(3.461236);
        assertThat((Double) t.get("longitud")).isEqualTo(-76.511479);
        Map<String, Object> sm = jdbc.queryForMap("SELECT * FROM catalogo.dispositivo WHERE dispositivo_id = 'SM-0001'");
        assertThat(sm.get("tipo_usuario")).isEqualTo("Residencial");
        assertThat((Double) sm.get("latitud")).isEqualTo(3.461102);
        assertThat(jdbc.queryForObject("SELECT latitud IS NULL FROM catalogo.dispositivo "
                + "WHERE dispositivo_id = 'MACRO-T-101'", Boolean.class)).isTrue();
    }

    @Test
    void los30OperadoresTienenUsuarioYSuCircuitoAsignado() {
        assertThat(contar("catalogo.operador")).isEqualTo(30);
        assertThat(contar("catalogo.asignacion")).isEqualTo(30);
        Map<String, Long> porCircuito = jdbc.queryForList(
                "SELECT circuito_id, count(*) AS n FROM catalogo.asignacion GROUP BY circuito_id").stream()
                .collect(Collectors.toMap(r -> (String) r.get("circuito_id"), r -> (Long) r.get("n")));
        assertThat(porCircuito).containsEntry("MT-01", 8L).containsEntry("MT-02", 8L)
                .containsEntry("MT-03", 7L).containsEntry("MT-04", 7L);
        assertThat(jdbc.queryForObject("SELECT usuario_id FROM catalogo.operador WHERE operador_id = 'OP-01'",
                String.class)).isEqualTo("op01");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM catalogo.operador WHERE usuario_id IS NOT NULL",
                Long.class)).isEqualTo(30);
    }

    @Test
    void recargarNoDuplicaNada() {
        recargar();
        recargar();
        assertThat(contar("catalogo.circuito")).isEqualTo(4);
        assertThat(contar("catalogo.transformador")).isEqualTo(80);
        assertThat(contar("catalogo.dispositivo")).isEqualTo(720);
        assertThat(contar("catalogo.operador")).isEqualTo(30);
        assertThat(contar("catalogo.asignacion")).isEqualTo(30);
        assertThat(contar("organizacion.usuario")).isEqualTo(32);
    }

    @Test
    void unCambioDelAdministradorEnLasAsignacionesSobreviveAlReinicio() {
        jdbc.update("DELETE FROM catalogo.asignacion WHERE operador_id = 'OP-01'");
        jdbc.update("INSERT INTO catalogo.asignacion (operador_id, circuito_id) VALUES ('OP-01', 'MT-04')");
        recargar();
        assertThat(jdbc.queryForList("SELECT circuito_id FROM catalogo.asignacion WHERE operador_id = 'OP-01'",
                String.class)).containsExactly("MT-04");
    }

    @Test
    void losUsuariosIniciales() {
        assertThat(contar("organizacion.usuario")).isEqualTo(32);
        Map<String, Long> roles = jdbc.queryForList("SELECT rol, count(*) AS n FROM organizacion.usuario GROUP BY rol")
                .stream().collect(Collectors.toMap(r -> (String) r.get("rol"), r -> (Long) r.get("n")));
        assertThat(roles).containsEntry("OPERADOR", 30L).containsEntry("ADMINISTRADOR", 1L)
                .containsEntry("ANALISTA_PERDIDAS", 1L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM organizacion.usuario WHERE activo", Long.class)).isEqualTo(32);
    }

    @Test
    void lasContrasenasSeGuardanConBcrypt() {
        for (String[] par : List.of(new String[] {"op01", "op01-dev"}, new String[] {"admin", "admin-dev"},
                new String[] {"analista", "analista-dev"})) {
            String hash = jdbc.queryForObject("SELECT hash_clave FROM organizacion.usuario WHERE usuario_id = ?",
                    String.class, par[0]);
            assertThat(hash).startsWith("$2").doesNotContain(par[1]);
            assertThat(encoder.matches(par[1], hash)).isTrue();
            assertThat(encoder.matches("otra", hash)).isFalse();
        }
    }

    @Test
    void recargarNoPisaLaContrasenaNiElEstadoDeUnUsuarioExistente() {
        String nuevo = encoder.encode("clave-cambiada");
        jdbc.update("UPDATE organizacion.usuario SET hash_clave = ?, activo = false, nombre = 'x' WHERE usuario_id = 'op02'",
                nuevo);
        recargar();
        Map<String, Object> u = jdbc.queryForMap("SELECT * FROM organizacion.usuario WHERE usuario_id = 'op02'");
        assertThat(u.get("hash_clave")).isEqualTo(nuevo);
        assertThat(u.get("activo")).isEqualTo(false);
        assertThat(u.get("nombre")).isEqualTo("Operador 02");   // nombre y rol sí se actualizan desde la configuración
    }
}
