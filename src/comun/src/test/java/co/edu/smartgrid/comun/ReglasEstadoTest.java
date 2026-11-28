package co.edu.smartgrid.comun;

import co.edu.smartgrid.comun.estado.EstadoRed;
import co.edu.smartgrid.comun.estado.InterpretacionEvento;
import co.edu.smartgrid.comun.estado.ReglasEstado;
import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.EstadoOperativo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static co.edu.smartgrid.comun.modelo.EstadoOperativo.ADVERTENCIA;
import static co.edu.smartgrid.comun.modelo.EstadoOperativo.CORTE;
import static co.edu.smartgrid.comun.modelo.EstadoOperativo.NORMAL;
import static co.edu.smartgrid.comun.modelo.EstadoOperativo.SOSPECHA_FRAUDE;
import static org.assertj.core.api.Assertions.assertThat;

class ReglasEstadoTest {

    private final ReglasEstado reglas = ReglasEstado.porDefecto();

    @Test
    void tablaCodigoEstadoDeLaConfiguracion() {
        assertThat(reglas.interpretar("NORMAL").estado()).contains(NORMAL);
        assertThat(reglas.interpretar("VOLTAGE_SAG").estado()).contains(ADVERTENCIA);
        assertThat(reglas.interpretar("OVERLOAD").estado()).contains(ADVERTENCIA);
        assertThat(reglas.interpretar("LAST_GASP").estado()).contains(CORTE);
        assertThat(reglas.interpretar("TAMPER_ALARM").estado()).contains(SOSPECHA_FRAUDE);
    }

    @Test
    void severidadCorteSospechaAdvertenciaNormal() {
        assertThat(reglas.masSevero(List.of(NORMAL, ADVERTENCIA, SOSPECHA_FRAUDE, CORTE))).isEqualTo(CORTE);
        assertThat(reglas.masSevero(List.of(NORMAL, ADVERTENCIA, SOSPECHA_FRAUDE))).isEqualTo(SOSPECHA_FRAUDE);
        assertThat(reglas.masSevero(List.of(NORMAL, ADVERTENCIA))).isEqualTo(ADVERTENCIA);
        assertThat(reglas.masSevero(List.of())).isEqualTo(NORMAL);
    }

    @Test
    void codigoDesconocidoSeRegistraConPrioridadMediaYNoCambiaElEstado() {
        InterpretacionEvento i = reglas.interpretar("EVENTO_NUEVO");
        assertThat(i.desconocido()).isTrue();
        assertThat(i.codigoRegistrado()).isEqualTo("CODIGO_DESCONOCIDO");
        assertThat(i.prioridad()).contains("Media");
        assertThat(i.estado()).isEmpty();
    }

    @Test
    void ultimoDatagramaDefineElEstadoDelDispositivoSalvoLoPersistente() {
        // por orden de medición: LAST_GASP (t10) y NORMAL (t40) dejan NORMAL, pero la sospecha de fraude persiste
        var ds = List.of(dg("2025-01-01T00:00:10Z", "LAST_GASP"), dg("2025-01-01T00:00:40Z", "NORMAL"),
                dg("2025-01-01T00:00:00Z", "TAMPER_ALARM"));
        assertThat(EstadoRed.estadoDispositivo(ds, reglas)).isEqualTo(SOSPECHA_FRAUDE);
        var sinFraude = List.of(dg("2025-01-01T00:00:10Z", "LAST_GASP"), dg("2025-01-01T00:00:40Z", "NORMAL"));
        assertThat(EstadoRed.estadoDispositivo(sinFraude, reglas)).isEqualTo(NORMAL);
    }

    @Test
    void unCodigoDesconocidoNoCambiaElEstadoPrevio() {
        var ds = List.of(dg("2025-01-01T00:00:00Z", "LAST_GASP"), dg("2025-01-01T00:00:30Z", "EVENTO_NUEVO"));
        assertThat(EstadoRed.estadoDispositivo(ds, reglas)).isEqualTo(CORTE);
    }

    @Test
    void estadoDeTransformadorYCircuitoEsElMasSevero() {
        var topo = DatosDePrueba.topologia();
        Map<String, EstadoOperativo> dispositivos = Map.of("SM-0001", ADVERTENCIA, "SM-0002", SOSPECHA_FRAUDE);
        Map<String, EstadoOperativo> trafos = EstadoRed.porTransformador(topo, reglas, dispositivos);
        assertThat(trafos.get("T-101")).isEqualTo(SOSPECHA_FRAUDE);
        assertThat(trafos.get("T-102")).isEqualTo(NORMAL);
        Map<String, EstadoOperativo> circuitos = EstadoRed.porCircuito(topo, reglas,
                Map.of("T-101", SOSPECHA_FRAUDE, "T-102", CORTE));
        assertThat(circuitos.get("MT-01")).isEqualTo(CORTE);
        assertThat(circuitos.get("MT-02")).isEqualTo(NORMAL);
    }

    @Test
    void unEventoNuevoSoloRequiereCambiarLaConfiguracion(@TempDir Path tmp) throws IOException {
        Path estados = tmp.resolve("estados.csv");
        Files.writeString(estados, "codigo_evento,estado\nNORMAL,NORMAL\nEVENTO_NUEVO,CORTE\n");
        Path sev = tmp.resolve("sev.csv");
        Files.writeString(sev, "estado,severidad\nNORMAL,0\nADVERTENCIA,1\nSOSPECHA_FRAUDE,2\nCORTE,3\n");
        ReglasEstado nuevas = ReglasEstado.cargar(estados, sev);
        assertThat(nuevas.interpretar("EVENTO_NUEVO").estado()).contains(CORTE);
        assertThat(reglas.interpretar("EVENTO_NUEVO").desconocido()).isTrue();
    }

    @Test
    void rutaPrioritariaSaleDeLaConfiguracion() {
        assertThat(reglas.interpretar("LAST_GASP").rutaPrioritaria()).isTrue();
        assertThat(reglas.interpretar("TAMPER_ALARM").rutaPrioritaria()).isTrue();
        assertThat(reglas.interpretar("NORMAL").rutaPrioritaria()).isFalse();
        assertThat(reglas.interpretar("VOLTAGE_SAG").rutaPrioritaria()).isFalse();
        assertThat(reglas.interpretar("OVERLOAD").rutaPrioritaria()).isFalse();
        assertThat(reglas.interpretar("EVENTO_NUEVO").rutaPrioritaria()).isFalse();
    }

    @Test
    void sinLaColumnaRutaPrioritariaNingunCodigoLaTiene(@TempDir Path dir) throws IOException {
        ReglasEstado r = reglasDesde(dir, """
                codigo_evento,estado,prioridad,categoria,retencion
                LAST_GASP,CORTE,Crítica,TECNICO,HASTA_RESTABLECIMIENTO
                """);
        assertThat(r.interpretar("LAST_GASP").rutaPrioritaria()).isFalse();
    }

    @Test
    void unCodigoNuevoEntraALaRutaPrioritariaSoloPorConfiguracion(@TempDir Path dir) throws IOException {
        ReglasEstado r = reglasDesde(dir, """
                codigo_evento,estado,prioridad,categoria,retencion,ruta_prioritaria
                SOBRETENSION,ADVERTENCIA,Media,TECNICO,TRANSITORIO,true
                OVERLOAD,ADVERTENCIA,Media,TECNICO,TRANSITORIO,false
                """);
        assertThat(r.interpretar("SOBRETENSION").rutaPrioritaria()).isTrue();
        assertThat(r.interpretar("OVERLOAD").rutaPrioritaria()).isFalse();
    }

    private static ReglasEstado reglasDesde(Path dir, String estadosCsv) throws IOException {
        Path estados = dir.resolve("estados.csv");
        Files.writeString(estados, estadosCsv);
        Path severidad = dir.resolve("severidad.csv");
        Files.writeString(severidad, """
                estado,severidad
                NORMAL,0
                ADVERTENCIA,1
                SOSPECHA_FRAUDE,2
                CORTE,3
                """);
        return ReglasEstado.cargar(estados, severidad);
    }

    private static Datagrama dg(String ts, String codigo) {
        return new Datagrama(UUID.randomUUID(), "SM-0001", "T-101", Instant.parse(ts), new BigDecimal("120"),
                new BigDecimal("0.5"), new BigDecimal("100"), codigo, Instant.parse(ts));
    }
}
