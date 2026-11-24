package co.edu.smartgrid.simulador;

import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.simulador.borde.AlmacenOutbox;
import co.edu.smartgrid.simulador.borde.Outbox;
import co.edu.smartgrid.simulador.borde.OutboxArchivo;
import co.edu.smartgrid.simulador.borde.OutboxMemoria;
import co.edu.smartgrid.simulador.borde.TipoMensaje;
import co.edu.smartgrid.simulador.generacion.Corrida;
import co.edu.smartgrid.simulador.generacion.Ids;
import co.edu.smartgrid.simulador.registro.RegistroEmitidos;
import co.edu.smartgrid.simulador.transporte.Transporte;
import co.edu.smartgrid.simulador.transporte.TransporteHttp;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** Identificador de corrida en los ids y entrega confiable de reportes de campo por el mismo Outbox. */
class CorridaYReportesTest {

    @TempDir
    Path tmp;

    private Opciones opciones(Path salida, String... extra) {
        String[] base = {"--velocidad=0", "--duracion=60", "--espera-final=5", "--reintento-inicial-ms=5",
                "--reintento-max-ms=20", "--data=" + Datos.DATA, "--salida=" + salida};
        String[] todos = new String[base.length + extra.length];
        System.arraycopy(base, 0, todos, 0, base.length);
        System.arraycopy(extra, 0, todos, base.length, extra.length);
        return Opciones.desdeArgs(todos);
    }

    private Simulador.Resultado correr(Opciones o, Transporte t, AlmacenOutbox outbox) throws Exception {
        try (RegistroEmitidos reg = new RegistroEmitidos(o.archivoRegistro(), outbox.hayPendientesEnDisco())) {
            return new Simulador(o, Datos.topologia(), CatalogoEventosCampo.porDefecto(), t, outbox, reg,
                    Clock.systemUTC()).ejecutar();
        }
    }

    private static Set<String> ids(List<Datagrama> ds) {
        return ds.stream().map(d -> d.id().toString()).collect(Collectors.toSet());
    }

    // ---- corrida ------------------------------------------------------------------------------------------

    @Test
    void sinCorridaSeGeneraUnaYSeGuardaEnLaSalidaYUnReinicioLaReutiliza() throws Exception {
        Path salida = tmp.resolve("s1");
        String c1 = Corrida.resolver(salida, null);
        assertThat(c1).isNotBlank();
        assertThat(Files.readString(salida.resolve("corrida.txt")).trim()).isEqualTo(c1);
        assertThat(Corrida.resolver(salida, null)).isEqualTo(c1);                  // reinicio sobre la misma salida
        assertThat(Corrida.resolver(tmp.resolve("s2"), null)).isNotEqualTo(c1);    // salida nueva
    }

    @Test
    void corridaExplicitaSeUsaYSeGuarda() throws Exception {
        Path salida = tmp.resolve("s1");
        assertThat(Corrida.resolver(salida, "exp-A")).isEqualTo("exp-A");
        assertThat(Corrida.resolver(salida, null)).isEqualTo("exp-A");
        assertThat(Corrida.resolver(salida, "exp-B")).isEqualTo("exp-B");
    }

    @Test
    void losIdsSeDerivanDeSemillaCorridaDispositivoYTick() {
        var base = Ids.datagrama(42, "c1", "SM-0001", 5);
        assertThat(Ids.datagrama(42, "c1", "SM-0001", 5)).isEqualTo(base);
        assertThat(Ids.datagrama(43, "c1", "SM-0001", 5)).isNotEqualTo(base);
        assertThat(Ids.datagrama(42, "c2", "SM-0001", 5)).isNotEqualTo(base);
        assertThat(Ids.datagrama(42, "c1", "SM-0002", 5)).isNotEqualTo(base);
        assertThat(Ids.datagrama(42, "c1", "SM-0001", 6)).isNotEqualTo(base);
        assertThat(Ids.lote(42, "c1", "T-101", 0, 0)).isNotEqualTo(Ids.lote(42, "c2", "T-101", 0, 0));
        assertThat(Ids.reporte(42, "c1", "k")).isNotEqualTo(Ids.reporte(42, "c2", "k"));
    }

    @Test
    void mismaCorridaMismosIdsYOtraCorridaOSalidaNuevaIdsDistintos() throws Exception {
        TransporteDePrueba a = new TransporteDePrueba();
        TransporteDePrueba mismaCorrida = new TransporteDePrueba();
        TransporteDePrueba otraCorrida = new TransporteDePrueba();
        TransporteDePrueba salidaNueva = new TransporteDePrueba();
        correr(opciones(tmp.resolve("a"), "--outbox=memoria", "--corrida=exp-1"), a, AlmacenOutbox.enMemoria());
        correr(opciones(tmp.resolve("b"), "--outbox=memoria", "--corrida=exp-1"), mismaCorrida, AlmacenOutbox.enMemoria());
        correr(opciones(tmp.resolve("c"), "--outbox=memoria", "--corrida=exp-2"), otraCorrida, AlmacenOutbox.enMemoria());
        correr(opciones(tmp.resolve("d"), "--outbox=memoria"), salidaNueva, AlmacenOutbox.enMemoria());
        correr(opciones(tmp.resolve("e"), "--outbox=memoria"), new TransporteDePrueba(), AlmacenOutbox.enMemoria());

        assertThat(ids(mismaCorrida.datagramas())).isEqualTo(ids(a.datagramas()));
        assertThat(ids(otraCorrida.datagramas())).doesNotContainAnyElementsOf(ids(a.datagramas()));
        assertThat(ids(salidaNueva.datagramas())).doesNotContainAnyElementsOf(ids(a.datagramas()));
        // los valores generados dependen solo de la semilla: mismos datos aunque cambien los ids
        assertThat(otraCorrida.datagramas().stream().map(Datagrama::energiaAcumuladaKwh).toList())
                .containsExactlyInAnyOrderElementsOf(a.datagramas().stream().map(Datagrama::energiaAcumuladaKwh).toList());
        // los lotes y los reportes también cambian con la corrida
        assertThat(otraCorrida.lotes.stream().map(l -> l.loteId()).toList())
                .doesNotContainAnyElementsOf(a.lotes.stream().map(l -> l.loteId()).toList());
    }

    @Test
    void losReportesDelCsvTambienCambianDeIdConLaCorrida() throws Exception {
        TransporteDePrueba a = new TransporteDePrueba();
        TransporteDePrueba b = new TransporteDePrueba();
        TransporteDePrueba c = new TransporteDePrueba();
        correr(opciones(tmp.resolve("a"), "--outbox=memoria", "--corrida=x", "--evento=REPORTES_CSV@0"), a, AlmacenOutbox.enMemoria());
        correr(opciones(tmp.resolve("b"), "--outbox=memoria", "--corrida=x", "--evento=REPORTES_CSV@0"), b, AlmacenOutbox.enMemoria());
        correr(opciones(tmp.resolve("c"), "--outbox=memoria", "--corrida=y", "--evento=REPORTES_CSV@0"), c, AlmacenOutbox.enMemoria());
        assertThat(a.reportes).extracting(ReporteCampo::id).containsExactlyInAnyOrderElementsOf(
                b.reportes.stream().map(ReporteCampo::id).toList());
        assertThat(c.reportes).extracting(ReporteCampo::id).doesNotContainAnyElementsOf(
                a.reportes.stream().map(ReporteCampo::id).toList());
        assertThat(a.reportes).extracting(ReporteCampo::referenciaExterna).contains("REP-2025-0104");
    }

    // ---- reportes por el mismo Outbox ---------------------------------------------------------------------

    @Test
    void outboxArchivoGuardaReportesYLosRetomaTrasUnReinicio() {
        Path dir = tmp.resolve("outbox").resolve("terminal").resolve("CUAD-02");
        ReporteCampo r = new ReporteCampo(Ids.reporte(1, "c", "k"), "CUAD-02", "T-101", "SM-0002",
                "FUSIBLE_PRIMARIO_FUNDIDO", java.time.Instant.parse("2025-01-14T09:30:00Z"),
                java.time.Instant.parse("2025-01-14T09:30:02Z"), "REP-2025-0104");
        OutboxArchivo<ReporteCampo> a = new OutboxArchivo<>(dir, TipoMensaje.REPORTE);
        a.persistBatch(r);
        assertThat(a.pendientes()).isEqualTo(1);

        OutboxArchivo<ReporteCampo> reiniciado = new OutboxArchivo<>(dir, TipoMensaje.REPORTE);
        assertThat(reiniciado.pendientes()).isEqualTo(1);
        assertThat(reiniciado.fetchPending()).singleElement().usingRecursiveComparison().isEqualTo(r);
        reiniciado.markAck(r.id());
        assertThat(new OutboxArchivo<>(dir, TipoMensaje.REPORTE).pendientes()).isZero();
    }

    @Test
    void sinIngestaElReporteQuedaEnElOutboxYTrasReiniciarSeEntregaConElMismoId() throws Exception {
        Path salida = tmp.resolve("salida");
        Path outboxDir = salida.resolve("outbox");

        // proceso 1: la ingesta no responde
        Opciones o1 = opciones(salida, "--duracion=30", "--espera-final=1", "--evento=REPORTE@0:ACEITE_DIELECTRICO_DEGRADADO:T-101");
        AlmacenOutbox outbox1 = new AlmacenOutbox(outboxDir);
        Simulador.Resultado r1;
        try (TransporteHttp caido = new TransporteHttp("http://127.0.0.1:1")) {
            r1 = correr(o1, caido, outbox1);
        }
        assertThat(r1.reportesPendientes()).isEqualTo(1);
        assertThat(r1.lotesPendientes()).isEqualTo(80);
        AlmacenOutbox leido = new AlmacenOutbox(outboxDir);
        assertThat(leido.terminalesEnDisco()).containsExactly("CUAD-01", "CUAD-02", "CUAD-03", "CUAD-04", "CUAD-05");
        ReporteCampo pendiente = leido.terminalesEnDisco().stream().flatMap(c -> leido.terminal(c).fetchPending().stream())
                .findFirst().orElseThrow();
        Set<String> idsLotes = Datos.topologia().transformadores().stream()
                .flatMap(t -> leido.macro(t.macromedidorId()).fetchPending().stream())
                .flatMap(l -> l.datagramas().stream()).map(d -> d.id().toString()).collect(Collectors.toSet());
        assertThat(idsLotes).hasSize(720);

        // proceso 2: misma salida (se reutiliza la corrida), sin ticks nuevos; la ingesta ya responde
        Opciones o2 = opciones(salida, "--duracion=0");
        assertThat(o2.corrida).isNull();
        TransporteDePrueba ok = new TransporteDePrueba();
        Simulador.Resultado r2 = correr(o2, ok, new AlmacenOutbox(outboxDir));
        assertThat(r2.corrida()).isEqualTo(r1.corrida());
        assertThat(ok.reportes).extracting(ReporteCampo::id).containsExactly(pendiente.id());
        assertThat(ok.datagramas().stream().map(d -> d.id().toString()).collect(Collectors.toSet())).isEqualTo(idsLotes);
        assertThat(r2.reportesPendientes()).isZero();
        assertThat(r2.lotesPendientes()).isZero();
        assertThat(new AlmacenOutbox(outboxDir).hayPendientesEnDisco()).isFalse();
    }

    @Test
    void elReporteSeReintentaConBackoffHastaRecibirConfirmacion() throws Exception {
        TransporteDePrueba falla3 = new TransporteDePrueba(3);   // las 3 primeras llamadas fallan
        OutboxMemoria<ReporteCampo> outbox = new OutboxMemoria<>(TipoMensaje.REPORTE);
        var ejecutor = new java.util.concurrent.ScheduledThreadPoolExecutor(1);
        try (RegistroEmitidos reg = new RegistroEmitidos(tmp.resolve("reg.csv"), false)) {
            var terminal = new co.edu.smartgrid.simulador.borde.FieldTerminal("CUAD-01", outbox, falla3,
                    CatalogoEventosCampo.porDefecto(), Datos.topologia(), () -> false, ejecutor, reg,
                    new co.edu.smartgrid.simulador.borde.PoliticaReintento(5, 20), Clock.systemUTC(), 42, "c");
            var app = terminal.maintenanceApp();
            ReporteCampo r = app.reporte("k", "T-101", null, "FUSIBLE_PRIMARIO_FUNDIDO",
                    java.time.Instant.parse("2025-01-01T00:00:00Z"), null);
            app.submitOperation(r);
            assertThat(outbox.pendientes()).isEqualTo(1);   // guardado antes de enviarse
            for (int i = 0; i < 400 && outbox.pendientes() > 0; i++) {
                Thread.sleep(10);
            }
            assertThat(outbox.pendientes()).isZero();
            assertThat(falla3.llamadas.get()).isEqualTo(4);
            assertThat(falla3.reportes).extracting(ReporteCampo::id).containsExactly(r.id());
        } finally {
            ejecutor.shutdownNow();
        }
    }
}
