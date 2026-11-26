package co.edu.smartgrid.comun;

import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.comun.estado.EstadoDispositivo;
import co.edu.smartgrid.comun.estado.ReglasEstado;
import co.edu.smartgrid.comun.modelo.EstadoOperativo;
import co.edu.smartgrid.comun.modelo.Retencion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

import static co.edu.smartgrid.comun.modelo.EstadoOperativo.ADVERTENCIA;
import static co.edu.smartgrid.comun.modelo.EstadoOperativo.CORTE;
import static co.edu.smartgrid.comun.modelo.EstadoOperativo.NORMAL;
import static co.edu.smartgrid.comun.modelo.EstadoOperativo.SOSPECHA_FRAUDE;
import static org.assertj.core.api.Assertions.assertThat;

/** Retención del estado de un dispositivo (ADR 0008): transitorio, hasta restablecimiento y persistente. */
class RetencionEstadoTest {

    private final ReglasEstado reglas = ReglasEstado.porDefecto();
    private final CatalogoEventosCampo campo = CatalogoEventosCampo.porDefecto();

    private static Instant t(int s) {
        return Instant.parse("2025-01-01T00:00:00Z").plusSeconds(s);
    }

    private EstadoDispositivo dg(EstadoDispositivo e, String codigo, int s) {
        return reglas.aplicarDatagrama(e, codigo, t(s));
    }

    private EstadoOperativo efectivo(EstadoDispositivo e) {
        return reglas.efectivo(e);
    }

    // ---- configuración ----------------------------------------------------------------------------------

    @Test
    void laConfiguracionTraePrioridadCategoriaYRetencionDeLosCodigosDeDatagrama() {
        var lastGasp = reglas.interpretar("LAST_GASP");
        assertThat(lastGasp.prioridad()).contains("Crítica");
        assertThat(lastGasp.categoria()).contains("TECNICO");
        assertThat(lastGasp.retencion()).contains(Retencion.HASTA_RESTABLECIMIENTO);
        var tamper = reglas.interpretar("TAMPER_ALARM");
        assertThat(tamper.prioridad()).contains("Alta");
        assertThat(tamper.categoria()).contains("FRAUDE");
        assertThat(tamper.retencion()).contains(Retencion.PERSISTENTE);
        assertThat(reglas.interpretar("VOLTAGE_SAG").prioridad()).contains("Media");
        assertThat(reglas.interpretar("VOLTAGE_SAG").retencion()).contains(Retencion.TRANSITORIO);
        assertThat(reglas.interpretar("OVERLOAD").retencion()).contains(Retencion.TRANSITORIO);
        var normal = reglas.interpretar("NORMAL");
        assertThat(normal.prioridad()).isEmpty();
        assertThat(normal.retencion()).isEmpty();
    }

    @Test
    void elCatalogoDeCampoTraeLaRetencionDeCadaCodigo() {
        assertThat(campo.buscar("FUSIBLE_PRIMARIO_FUNDIDO").orElseThrow().retencion())
                .isEqualTo(Retencion.HASTA_RESTABLECIMIENTO);
        assertThat(campo.buscar("SOBRECARGA_TERMICA_TRANSFORMADOR").orElseThrow().retencion())
                .isEqualTo(Retencion.TRANSITORIO);
        assertThat(campo.buscar("ACEITE_DIELECTRICO_DEGRADADO").orElseThrow().retencion())
                .isEqualTo(Retencion.TRANSITORIO);
        for (String fraude : new String[] {"DERIVACION_CLANDESTINA_BYPASS", "DERIVACION_NO_AUTORIZADA_ACOMETIDA",
                "ACOMETIDA_INDUSTRIAL_INTERVENIDA", "SELLO_ROTO_BORNERA_MANIPULADA", "ADULTERACION_BORNERA_COMERCIAL"}) {
            assertThat(campo.buscar(fraude).orElseThrow().retencion()).as(fraude).isEqualTo(Retencion.PERSISTENTE);
        }
    }

    @Test
    void sinColumnasOpcionalesLaRetencionEsLaDelEstado(@TempDir Path tmp) throws IOException {
        Path estados = tmp.resolve("estados.csv");
        Files.writeString(estados, "codigo_evento,estado\nNORMAL,NORMAL\nA,ADVERTENCIA\nC,CORTE\nS,SOSPECHA_FRAUDE\n");
        Path sev = tmp.resolve("sev.csv");
        Files.writeString(sev, "estado,severidad\nNORMAL,0\nADVERTENCIA,1\nSOSPECHA_FRAUDE,2\nCORTE,3\n");
        ReglasEstado r = ReglasEstado.cargar(estados, sev);
        assertThat(r.interpretar("A").retencion()).contains(Retencion.TRANSITORIO);
        assertThat(r.interpretar("C").retencion()).contains(Retencion.HASTA_RESTABLECIMIENTO);
        assertThat(r.interpretar("S").retencion()).contains(Retencion.PERSISTENTE);
        assertThat(r.interpretar("A").prioridad()).isEmpty();
    }

    @Test
    void unaRetencionExplicitaEnLaConfiguracionManda(@TempDir Path tmp) throws IOException {
        Path estados = tmp.resolve("estados.csv");
        Files.writeString(estados, "codigo_evento,estado,prioridad,categoria,retencion\nNORMAL,NORMAL,,,\n"
                + "SAG_LARGO,ADVERTENCIA,Alta,TECNICO,PERSISTENTE\n");
        Path sev = tmp.resolve("sev.csv");
        Files.writeString(sev, "estado,severidad\nNORMAL,0\nADVERTENCIA,1\nSOSPECHA_FRAUDE,2\nCORTE,3\n");
        ReglasEstado r = ReglasEstado.cargar(estados, sev);
        assertThat(r.interpretar("SAG_LARGO").retencion()).contains(Retencion.PERSISTENTE);
        var e = r.aplicarDatagrama(EstadoDispositivo.NORMAL, "SAG_LARGO", t(0));
        e = r.aplicarDatagrama(e, "NORMAL", t(30));
        assertThat(r.efectivo(e)).isEqualTo(ADVERTENCIA);
    }

    // ---- TRANSITORIO ------------------------------------------------------------------------------------

    @Test
    void advertenciaTransitoriaLaLimpiaLaSiguienteLecturaNormal() {
        var e = dg(EstadoDispositivo.NORMAL, "VOLTAGE_SAG", 0);
        assertThat(efectivo(e)).isEqualTo(ADVERTENCIA);
        assertThat(efectivo(dg(e, "NORMAL", 30))).isEqualTo(NORMAL);
        var o = dg(EstadoDispositivo.NORMAL, "OVERLOAD", 0);
        assertThat(efectivo(o)).isEqualTo(ADVERTENCIA);
        assertThat(efectivo(dg(o, "NORMAL", 30))).isEqualTo(NORMAL);
    }

    // ---- HASTA_RESTABLECIMIENTO ---------------------------------------------------------------------------

    @Test
    void cortePorLastGaspDuraHastaQueElDispositivoVuelveATransmitir() {
        var e = dg(EstadoDispositivo.NORMAL, "LAST_GASP", 0);
        assertThat(efectivo(e)).isEqualTo(CORTE);
        assertThat(efectivo(e)).as("sin nuevos datagramas sigue en CORTE").isEqualTo(CORTE);
        assertThat(efectivo(dg(e, "NORMAL", 90))).isEqualTo(NORMAL);          // vuelve a transmitir
        assertThat(efectivo(dg(e, "VOLTAGE_SAG", 90))).isEqualTo(ADVERTENCIA); // transmite, con otra condición
    }

    // ---- PERSISTENTE ------------------------------------------------------------------------------------

    @Test
    void sospechaDeFraudeSeMantieneAunqueElDispositivoVuelvaANormal() {
        var e = dg(EstadoDispositivo.NORMAL, "TAMPER_ALARM", 0);
        assertThat(efectivo(e)).isEqualTo(SOSPECHA_FRAUDE);
        e = dg(e, "NORMAL", 30);
        e = dg(e, "NORMAL", 60);
        assertThat(efectivo(e)).isEqualTo(SOSPECHA_FRAUDE);
    }

    @Test
    void elCorteEsMasSeveroQueElFraudeYAlRestablecerseQuedaElFraude() {
        var e = dg(EstadoDispositivo.NORMAL, "TAMPER_ALARM", 0);
        e = dg(e, "LAST_GASP", 30);
        assertThat(efectivo(e)).isEqualTo(CORTE);
        e = dg(e, "NORMAL", 120);
        assertThat(efectivo(e)).isEqualTo(SOSPECHA_FRAUDE);
    }

    @Test
    void unaAdvertenciaNoReemplazaUnaSospechaPersistente() {
        var e = dg(EstadoDispositivo.NORMAL, "TAMPER_ALARM", 0);
        e = dg(e, "VOLTAGE_SAG", 30);
        assertThat(efectivo(e)).isEqualTo(SOSPECHA_FRAUDE);
        assertThat(efectivo(dg(e, "NORMAL", 60))).isEqualTo(SOSPECHA_FRAUDE);
    }

    // ---- códigos desconocidos y orden ----------------------------------------------------------------------

    @Test
    void unCodigoDesconocidoNoCambiaNada() {
        var e = dg(EstadoDispositivo.NORMAL, "LAST_GASP", 0);
        assertThat(dg(e, "EVENTO_NUEVO", 30)).isEqualTo(e);
        assertThat(dg(EstadoDispositivo.NORMAL, "EVENTO_NUEVO", 0)).isEqualTo(EstadoDispositivo.NORMAL);
    }

    @Test
    void unDatagramaAntiguoQueLlegaTardeNoPisaElEstadoMasNuevo() {
        var e = dg(EstadoDispositivo.NORMAL, "NORMAL", 100);
        e = dg(e, "LAST_GASP", 50);                  // medido antes del último NORMAL: ya no aplica
        assertThat(efectivo(e)).isEqualTo(NORMAL);
        assertThat(e.vigenteDesde()).isEqualTo(t(100));
    }

    @Test
    void unTamperAntiguoQueLlegaTardeSiQuedaPorqueEsPersistente() {
        var e = dg(EstadoDispositivo.NORMAL, "NORMAL", 100);
        e = dg(e, "TAMPER_ALARM", 50);
        assertThat(efectivo(e)).isEqualTo(SOSPECHA_FRAUDE);
    }

    // ---- reportes de campo ---------------------------------------------------------------------------------

    @Test
    void reporteDeCorteDuraHastaLaSiguienteTransmision() {
        var fusible = campo.buscar("FUSIBLE_PRIMARIO_FUNDIDO").orElseThrow();
        var e = reglas.aplicarReporte(EstadoDispositivo.NORMAL, fusible, t(0));
        assertThat(efectivo(e)).isEqualTo(CORTE);
        assertThat(efectivo(dg(e, "NORMAL", 30))).isEqualTo(NORMAL);
    }

    @Test
    void reporteTransitorioLoLimpiaUnaLecturaNormal() {
        var sobrecarga = campo.buscar("SOBRECARGA_TERMICA_TRANSFORMADOR").orElseThrow();
        var e = reglas.aplicarReporte(EstadoDispositivo.NORMAL, sobrecarga, t(0));
        assertThat(efectivo(e)).isEqualTo(ADVERTENCIA);
        assertThat(efectivo(dg(e, "NORMAL", 30))).isEqualTo(NORMAL);
    }

    @Test
    void reporteDeFraudeEsPersistenteYNoLoLimpiaNingunaLectura() {
        var bypass = campo.buscar("DERIVACION_CLANDESTINA_BYPASS").orElseThrow();
        var e = reglas.aplicarReporte(EstadoDispositivo.NORMAL, bypass, t(0));
        assertThat(efectivo(e)).isEqualTo(SOSPECHA_FRAUDE);
        e = dg(e, "NORMAL", 30);
        e = dg(e, "NORMAL", 60);
        assertThat(efectivo(e)).isEqualTo(SOSPECHA_FRAUDE);
    }

    @Test
    void unReporteAnteriorALaUltimaTransmisionYaNoAplica() {
        var fusible = campo.buscar("FUSIBLE_PRIMARIO_FUNDIDO").orElseThrow();
        var e = dg(EstadoDispositivo.NORMAL, "NORMAL", 100);
        e = reglas.aplicarReporte(e, fusible, t(50));
        assertThat(efectivo(e)).isEqualTo(NORMAL);
    }

    // ---- desempate por instante (ADR 0008) ------------------------------------------------------------------

    @Test
    void unaLecturaConElMismoInstanteQueElEstadoVigenteNoLoTermina() {
        var fusible = campo.buscar("FUSIBLE_PRIMARIO_FUNDIDO").orElseThrow();
        var e = reglas.aplicarReporte(EstadoDispositivo.NORMAL, fusible, t(30));
        assertThat(efectivo(dg(e, "NORMAL", 30))).isEqualTo(CORTE);          // mismo instante: no termina
        assertThat(efectivo(dg(e, "NORMAL", 29))).isEqualTo(CORTE);          // anterior: tampoco
        assertThat(efectivo(dg(e, "NORMAL", 31))).isEqualTo(NORMAL);         // estrictamente posterior: sí
    }

    @Test
    void unReporteConElMismoInstanteQueUnaLecturaSiSeAplica() {
        var fusible = campo.buscar("FUSIBLE_PRIMARIO_FUNDIDO").orElseThrow();
        var e = dg(EstadoDispositivo.NORMAL, "NORMAL", 30);
        assertThat(efectivo(reglas.aplicarReporte(e, fusible, t(30)))).isEqualTo(CORTE);   // el reporte gana el empate
    }

    // ---- persistencia de las dos capas ----------------------------------------------------------------------

    @Test
    void lasDosCapasSeReconstruyenDesdeElEstadoEfectivoYElPersistente() {
        var corteMasFraude = dg(dg(EstadoDispositivo.NORMAL, "TAMPER_ALARM", 0), "LAST_GASP", 30);
        var vuelta = EstadoDispositivo.reconstruir(efectivo(corteMasFraude), corteMasFraude.persistente(), t(30), reglas);
        assertThat(efectivo(vuelta)).isEqualTo(CORTE);
        assertThat(efectivo(dg(vuelta, "NORMAL", 60))).isEqualTo(SOSPECHA_FRAUDE);
        var soloFraude = EstadoDispositivo.reconstruir(SOSPECHA_FRAUDE, SOSPECHA_FRAUDE, t(0), reglas);
        assertThat(efectivo(soloFraude)).isEqualTo(SOSPECHA_FRAUDE);
        assertThat(efectivo(dg(soloFraude, "NORMAL", 30))).isEqualTo(SOSPECHA_FRAUDE);
    }
}
