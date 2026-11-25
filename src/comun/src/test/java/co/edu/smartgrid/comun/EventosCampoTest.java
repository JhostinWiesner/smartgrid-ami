package co.edu.smartgrid.comun;

import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.comun.estado.EventoCampo;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.comun.topologia.CargadorEventosCuadrillas;
import org.junit.jupiter.api.Test;

import java.util.List;

import static co.edu.smartgrid.comun.modelo.EstadoOperativo.ADVERTENCIA;
import static co.edu.smartgrid.comun.modelo.EstadoOperativo.CORTE;
import static co.edu.smartgrid.comun.modelo.EstadoOperativo.SOSPECHA_FRAUDE;
import static org.assertj.core.api.Assertions.assertThat;

class EventosCampoTest {

    private final CatalogoEventosCampo catalogo = CatalogoEventosCampo.porDefecto();

    @Test
    void catalogoTieneLosOchoCodigosConCategoriaPrioridadYEstado() {
        assertThat(catalogo.codigos()).hasSize(8);
        EventoCampo f = catalogo.buscar("FUSIBLE_PRIMARIO_FUNDIDO").orElseThrow();
        assertThat(f.categoria()).isEqualTo("TECNICO");
        assertThat(f.prioridad()).isEqualTo("Alta");
        assertThat(f.estado()).isEqualTo(CORTE);
        assertThat(f.texto()).isEqualTo("Fusible primario fundido");
        assertThat(catalogo.buscar("ACEITE_DIELECTRICO_DEGRADADO").orElseThrow().estado()).isEqualTo(ADVERTENCIA);
        assertThat(catalogo.buscar("SELLO_ROTO_BORNERA_MANIPULADA").orElseThrow().prioridad()).isEqualTo("Crítica");
        assertThat(catalogo.buscar("SELLO_ROTO_BORNERA_MANIPULADA").orElseThrow().estado())
                .isEqualTo(SOSPECHA_FRAUDE);
    }

    @Test
    void codigoFueraDelCatalogoNoExiste() {
        assertThat(catalogo.buscar("TEXTO_LIBRE")).isEmpty();
    }

    @Test
    void cargadorNormalizaMacroSinGuionYElRestoDeReportesQuedaValido() {
        var topo = DatosDePrueba.topologia();
        List<ReporteCampo> reportes = CargadorEventosCuadrillas.cargar(
                DatosDePrueba.DATA.resolve("eventos_cuadrillas.csv"), catalogo);
        assertThat(reportes).hasSize(7);
        ReporteCampo macro = reportes.stream().filter(r -> "REP-2025-1020".equals(r.referenciaExterna()))
                .findFirst().orElseThrow();
        assertThat(macro.medidorId()).isEqualTo("MACRO-T-101");
        assertThat(macro.cuadrillaId()).isEqualTo("CUAD-01");
        assertThat(macro.tipoEventoCampo()).isEqualTo("SOBRECARGA_TERMICA_TRANSFORMADOR");
        assertThat(reportes).allSatisfy(r -> {
            assertThat(topo.existeDispositivo(r.medidorId())).isTrue();
            assertThat(catalogo.buscar(r.tipoEventoCampo())).isPresent();
        });
    }

    @Test
    void laIngestaNoNormalizaElIdSinGuion() {
        assertThat(DatosDePrueba.topologia().existeDispositivo("MACRO-T101")).isFalse();
        assertThat(DatosDePrueba.topologia().existeDispositivo("MACRO-T-101")).isTrue();
    }

    @Test
    void normalizadorSoloTocaMacroSinGuion() {
        assertThat(CargadorEventosCuadrillas.normalizarDispositivo("MACRO-T101")).isEqualTo("MACRO-T-101");
        assertThat(CargadorEventosCuadrillas.normalizarDispositivo("MACRO-T-101")).isEqualTo("MACRO-T-101");
        assertThat(CargadorEventosCuadrillas.normalizarDispositivo("SM-0001")).isEqualTo("SM-0001");
    }

    @Test
    void conTopologiaElCargadorDescartaElMedidorQueNoPerteneceAlTransformador() {
        var topo = DatosDePrueba.topologia();
        List<ReporteCampo> reportes = CargadorEventosCuadrillas.cargar(
                DatosDePrueba.DATA.resolve("eventos_cuadrillas.csv"), catalogo, topo);
        assertThat(reportes).hasSize(7);
        // el dato correcto es el transformador (ver docs/calidad-datos.md): REP-0211 (T-412), 0415 (T-308) y 0814 (T-205)
        for (String ref : List.of("REP-2025-0211", "REP-2025-0415", "REP-2025-0814")) {
            ReporteCampo r = reportes.stream().filter(x -> ref.equals(x.referenciaExterna())).findFirst().orElseThrow();
            assertThat(r.medidorId()).as(ref).isNull();
        }
        assertThat(reportes.stream().filter(r -> r.referenciaExterna().equals("REP-2025-0211")).findFirst().get()
                .transformadorId()).isEqualTo("T-412");
        // los demás conservan su medidor (y el macromedidor normalizado)
        assertThat(reportes.stream().filter(r -> r.referenciaExterna().equals("REP-2025-0104")).findFirst().get().medidorId())
                .isEqualTo("SM-0002");
        assertThat(reportes.stream().filter(r -> r.referenciaExterna().equals("REP-2025-1020")).findFirst().get().medidorId())
                .isEqualTo("MACRO-T-101");
        // todos quedan consistentes: sin medidor, o con un medidor de su transformador
        assertThat(reportes).allSatisfy(r -> assertThat(r.medidorId() == null
                || topo.admiteDispositivo(r.medidorId(), r.transformadorId())).isTrue());
        // sin topología no se corrige nada
        assertThat(CargadorEventosCuadrillas.cargar(DatosDePrueba.DATA.resolve("eventos_cuadrillas.csv"), catalogo).stream()
                .filter(r -> r.referenciaExterna().equals("REP-2025-0211")).findFirst().get().medidorId())
                .isEqualTo("SM-0504");
    }
}
