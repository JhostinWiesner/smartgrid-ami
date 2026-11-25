package co.edu.smartgrid.monolito;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Flyway aplica las cuatro carpetas de comun (catalogo, operacion, analitica, organizacion): V1 a V7. */
class MigracionesTest extends PruebaConBd {

    @Test
    void seAplicanLasSieteMigracionesSinErrores() {
        List<String> versiones = jdbc.queryForList(
                "SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank", String.class);
        assertThat(versiones).containsExactly("1", "2", "3", "4", "5", "6", "7");
    }

    @Test
    void existenLosCuatroEsquemasYSusTablas() {
        List<String> esquemas = jdbc.queryForList(
                "SELECT schema_name FROM information_schema.schemata WHERE schema_name IN "
                        + "('catalogo','operacion','analitica','organizacion')", String.class);
        assertThat(esquemas).containsExactlyInAnyOrder("catalogo", "operacion", "analitica", "organizacion");
        assertThat(jdbc.queryForList("SELECT table_name FROM information_schema.tables "
                + "WHERE table_schema = 'organizacion'", String.class)).containsExactly("usuario");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_inherits i JOIN pg_class c ON c.oid = i.inhparent "
                + "WHERE c.relname = 'lectura_historica'", Long.class)).isEqualTo(12);
    }

    @Test
    void v4PermiteResultadosSinDatosYDaEstadoALaEjecucion() {
        UUID ejecucion = UUID.randomUUID();
        jdbc.update("INSERT INTO analitica.ejecucion (ejecucion_id, implementacion, trabajadores, inicio) "
                + "VALUES (?, 'MONOLITO', 1, now())", ejecucion);
        assertThat(jdbc.queryForObject("SELECT estado FROM analitica.ejecucion WHERE ejecucion_id = ?", String.class,
                ejecucion)).isEqualTo("EN_CURSO");
        assertThat(jdbc.queryForObject("SELECT error FROM analitica.ejecucion WHERE ejecucion_id = ?", String.class,
                ejecucion)).isNull();
        // SIN_DATOS_MACROMEDIDOR: pérdidas, porcentaje y clasificación nulos, sin centinelas
        jdbc.update("INSERT INTO analitica.balance_transformador (ejecucion_id, transformador_id, circuito_id, mes, "
                + "energia_inyectada_kwh, energia_registrada_kwh, calidad) "
                + "VALUES (?, 'T-101', 'MT-01', '2025-01-01', 0, 1234.56, 'SIN_DATOS_MACROMEDIDOR')", ejecucion);
        assertThat(jdbc.queryForObject("SELECT perdidas_kwh IS NULL AND porcentaje_perdidas IS NULL "
                + "AND clasificacion IS NULL FROM analitica.balance_transformador WHERE ejecucion_id = ?",
                Boolean.class, ejecucion)).isTrue();
        jdbc.update("DELETE FROM analitica.balance_transformador WHERE ejecucion_id = ?", ejecucion);
        jdbc.update("DELETE FROM analitica.ejecucion WHERE ejecucion_id = ?", ejecucion);
    }

    @Test
    void v6YV7AgreganSusColumnas() {
        List<String> operador = jdbc.queryForList("SELECT column_name FROM information_schema.columns "
                + "WHERE table_schema = 'catalogo' AND table_name = 'operador'", String.class);
        assertThat(operador).contains("usuario_id");
        assertThat(jdbc.queryForObject("SELECT column_default FROM information_schema.columns WHERE table_schema = "
                + "'operacion' AND table_name = 'estado_actual' AND column_name = 'estado_persistente'", String.class))
                .contains("NORMAL");
    }
}
