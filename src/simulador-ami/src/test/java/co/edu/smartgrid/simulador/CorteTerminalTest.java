package co.edu.smartgrid.simulador;

import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.simulador.borde.AlmacenOutbox;
import co.edu.smartgrid.simulador.registro.RegistroEmitidos;
import co.edu.smartgrid.simulador.escenario.Escenario;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** FieldTerminal por cuadrilla y corte de red por terminal (CORTE_TERMINAL). */
class CorteTerminalTest {

    @TempDir
    Path tmp;

    private Opciones opciones(String... extra) {
        String[] base = {"--velocidad=10", "--intervalo=1", "--duracion=40", "--espera-final=10",
                "--reintento-inicial-ms=5", "--reintento-max-ms=20", "--outbox=memoria", "--data=" + Datos.DATA,
                "--salida=" + tmp.resolve("salida")};
        String[] todos = new String[base.length + extra.length];
        System.arraycopy(base, 0, todos, 0, base.length);
        System.arraycopy(extra, 0, todos, base.length, extra.length);
        return Opciones.desdeArgs(todos);
    }

    private Simulador.Resultado correr(Opciones o, TransporteDePrueba t, AlmacenOutbox almacen) throws Exception {
        try (RegistroEmitidos reg = new RegistroEmitidos(o.archivoRegistro(), almacen.hayPendientesEnDisco())) {
            return new Simulador(o, Datos.topologia(), CatalogoEventosCampo.porDefecto(), t, almacen, reg,
                    Clock.systemUTC()).ejecutar();
        }
    }

    // ---- sintaxis y validación --------------------------------------------------------------------------------

    @Test
    void corteTerminalSeAnalizaConCuadrillaYDuracion() {
        Escenario e = Escenario.construir(Datos.topologia(), CatalogoEventosCampo.porDefecto(),
                List.of("CORTE_TERMINAL@60:CUAD-03+120"), List.of());
        assertThat(e.sinRedTerminal("CUAD-03", 59)).isFalse();
        assertThat(e.sinRedTerminal("CUAD-03", 60)).isTrue();
        assertThat(e.sinRedTerminal("CUAD-03", 179)).isTrue();
        assertThat(e.sinRedTerminal("CUAD-03", 180)).isFalse();
        assertThat(e.sinRedTerminal("CUAD-01", 100)).isFalse();      // otros terminales no se ven afectados
        assertThat(e.sinRed("MACRO-T-101", 100)).isFalse();          // ni los macromedidores
        // no afecta a las condiciones de los dispositivos de medida
        assertThat(e.condicion("SM-0001", "T-101", "MT-01", 100, 30)).isSameAs(co.edu.smartgrid.simulador.escenario.Condicion.NORMAL);
    }

    @Test
    void corteTerminalExigeCuadrillaConfiguradaYDuracion() {
        var cat = CatalogoEventosCampo.porDefecto();
        assertThatThrownBy(() -> Escenario.construir(Datos.topologia(), cat, List.of("CORTE_TERMINAL@60:CUAD-09+10"), List.of()))
                .hasMessageContaining("cuadrilla no configurada");
        assertThatThrownBy(() -> Escenario.construir(Datos.topologia(), cat, List.of("CORTE_TERMINAL@60:CUAD-03"), List.of()))
                .hasMessageContaining("duración");
        // con una lista de cuadrillas configurada distinta
        assertThat(Escenario.construir(Datos.topologia(), cat, List.of("CUAD-09"), List.of("CORTE_TERMINAL@0:CUAD-09+5"),
                List.of()).sinRedTerminal("CUAD-09", 1)).isTrue();
    }

    @Test
    void reporteConCuadrillaExplicitaYMedidorEnCualquierOrden() {
        var cat = CatalogoEventosCampo.porDefecto();
        var a = Escenario.construir(Datos.topologia(), cat, List.of("REPORTE@5:ACEITE_DIELECTRICO_DEGRADADO:T-101:SM-0002:CUAD-04"), List.of());
        var b = Escenario.construir(Datos.topologia(), cat, List.of("REPORTE@5:ACEITE_DIELECTRICO_DEGRADADO:T-101:CUAD-04:SM-0002"), List.of());
        for (var e : List.of(a.eventos().get(0), b.eventos().get(0))) {
            assertThat(e.cuadrillaId()).isEqualTo("CUAD-04");
            assertThat(e.medidorId()).isEqualTo("SM-0002");
        }
        assertThatThrownBy(() -> Escenario.construir(Datos.topologia(), cat,
                List.of("REPORTE@5:ACEITE_DIELECTRICO_DEGRADADO:T-101:CUAD-77"), List.of()))
                .hasMessageContaining("cuadrilla no configurada");
    }

    @Test
    void lasCuadrillasSeConfiguranPorListaYUnReporteDeOtraFalla() {
        Opciones o = Opciones.desdeArgs("--cuadrillas=CUAD-01,CUAD-02");
        assertThat(o.cuadrillas).containsExactly("CUAD-01", "CUAD-02");
        assertThat(Opciones.desdeArgs().cuadrillas).containsExactly("CUAD-01", "CUAD-02", "CUAD-03", "CUAD-04", "CUAD-05");
    }

    // ---- ejecución completa ---------------------------------------------------------------------------------

    @Test
    void reportesDuranteElCorteQuedanEnSuOutboxYSeEntreganAlVolverLaRed() throws Exception {
        TransporteDePrueba t = new TransporteDePrueba();
        // CUAD-03 sin red de 10 s a 20 s simulados (1 s real); reporte a los 12 s, dentro del corte
        Simulador.Resultado r = correr(opciones("--evento=CORTE_TERMINAL@10:CUAD-03+10",
                "--evento=REPORTE@12:DERIVACION_CLANDESTINA_BYPASS:T-102:SM-0010:CUAD-03"), t, AlmacenOutbox.enMemoria());
        assertThat(t.reportes).singleElement().satisfies(rep -> {
            assertThat(rep.cuadrillaId()).isEqualTo("CUAD-03");
            assertThat(rep.tipoEventoCampo()).isEqualTo("DERIVACION_CLANDESTINA_BYPASS");
            assertThat(rep.medidorId()).isEqualTo("SM-0010");
        });
        assertThat(r.reportesPendientes()).isZero();
        assertThat(r.registro().sinConfirmar()).isZero();
        // el reporte tuvo que reintentarse (estaba cortado): más de un intento en el registro
        String fila = Files.readAllLines(opciones().archivoRegistro()).stream()
                .filter(l -> l.contains(",DERIVACION_CLANDESTINA_BYPASS,")).findFirst().orElseThrow();
        assertThat(Integer.parseInt(fila.split(",")[5])).isGreaterThan(1);
    }

    @Test
    void elCorteDeUnTerminalNoAfectaANingunOtroTerminalNiALosMacromedidores() throws Exception {
        TransporteDePrueba t = new TransporteDePrueba();
        // la ventana es larga (CUAD-03 sin red de 10 s a 30 s) y todos los terminales emiten un reporte dentro de ella
        Opciones o = opciones("--evento=CORTE_TERMINAL@10:CUAD-03+20",
                "--evento=REPORTE@12:ACEITE_DIELECTRICO_DEGRADADO:T-101:CUAD-01",
                "--evento=REPORTE@12:ACEITE_DIELECTRICO_DEGRADADO:T-102:CUAD-02",
                "--evento=REPORTE@12:ACEITE_DIELECTRICO_DEGRADADO:T-103:CUAD-03",
                "--evento=REPORTE@12:ACEITE_DIELECTRICO_DEGRADADO:T-104:CUAD-04",
                "--evento=REPORTE@12:ACEITE_DIELECTRICO_DEGRADADO:T-105:CUAD-05");
        Simulador.Resultado r = correr(o, t, AlmacenOutbox.enMemoria());

        // ningún dato se pierde: todo se entrega, y los 720 dispositivos emiten en los 40 intervalos
        assertThat(t.reportes).hasSize(5);
        assertThat(t.datagramas()).hasSize(720 * 40);
        assertThat(r.registro().sinConfirmar()).isZero();
        assertThat(r.lotesPendientes()).isZero();
        assertThat(r.reportesPendientes()).isZero();

        // solo el reporte de CUAD-03 se reintentó; los de los demás terminales se entregaron al primer intento
        Map<String, Integer> intentos = Files.readAllLines(o.archivoRegistro()).stream().skip(1)
                .map(l -> l.split(",")).filter(f -> f[2].equals("ACEITE_DIELECTRICO_DEGRADADO"))
                .collect(Collectors.toMap(f -> f[1], f -> Integer.parseInt(f[5])));
        assertThat(intentos).hasSize(5);
        assertThat(intentos.get("T-103")).isGreaterThan(1);
        assertThat(intentos.entrySet().stream().filter(e -> !e.getKey().equals("T-103")).map(Map.Entry::getValue))
                .containsOnly(1);

        // ni lotes ni macromedidores se reintentaron por el corte del terminal
        assertThat(r.reintentos()).as("reintentos de lotes").isZero();
        Set<String> lotes = t.datagramas().stream().map(Datagrama::transformadorId).collect(Collectors.toSet());
        assertThat(lotes).hasSize(80);
    }

    @Test
    void elEscenarioCorteTerminalCombinaCorteYReporteDeFraudeDuranteElCorte() {
        Opciones o = Opciones.desdeArgs("--escenario=corte-terminal");
        assertThat(o.eventos).contains("CORTE_TERMINAL@60:CUAD-03+120",
                "REPORTE@90:DERIVACION_CLANDESTINA_BYPASS:T-102:SM-0010:CUAD-03");
        assertThat(o.fraude).isEqualTo("T-102");
        Escenario e = Escenario.construir(Datos.topologia(), CatalogoEventosCampo.porDefecto(), o.cuadrillas, o.eventos, o.cortes);
        var reporte = e.reportesEn(90, 30).get(0);
        assertThat(reporte.cuadrillaId()).isEqualTo("CUAD-03");
        assertThat(e.sinRedTerminal("CUAD-03", 90)).as("el reporte de fraude cae dentro del corte").isTrue();
    }

    @Test
    void ejecutarElEscenarioCorteTerminalEntregaElReporteDeFraudeEmitidoDuranteElCorte() throws Exception {
        TransporteDePrueba t = new TransporteDePrueba();
        // el mismo escenario acelerado: corte de 60 s a 180 s simulados (velocidad 100 con intervalo 30 => tick cada 0.3 s)
        Opciones o = opciones("--escenario=corte-terminal", "--velocidad=100", "--intervalo=30", "--duracion=300");
        Simulador.Resultado r = correr(o, t, AlmacenOutbox.enMemoria());
        assertThat(t.reportes).extracting(ReporteCampo::tipoEventoCampo).containsExactly("DERIVACION_CLANDESTINA_BYPASS");
        assertThat(t.reportes.get(0).cuadrillaId()).isEqualTo("CUAD-03");
        assertThat(r.reportesPendientes()).isZero();
        assertThat(r.registro().sinConfirmar()).isZero();
    }
}
