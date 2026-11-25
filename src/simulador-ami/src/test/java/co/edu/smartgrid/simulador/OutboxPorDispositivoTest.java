package co.edu.smartgrid.simulador;

import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.LoteDatagramas;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.comun.modelo.RespuestaLote;
import co.edu.smartgrid.comun.modelo.RespuestaReporte;
import co.edu.smartgrid.simulador.borde.AlmacenOutbox;
import co.edu.smartgrid.simulador.borde.FieldTerminal;
import co.edu.smartgrid.simulador.borde.PoliticaReintento;
import co.edu.smartgrid.simulador.borde.TelemetrySender;
import co.edu.smartgrid.simulador.escenario.Escenario;
import co.edu.smartgrid.simulador.registro.RegistroEmitidos;
import co.edu.smartgrid.simulador.transporte.Json;
import co.edu.smartgrid.simulador.transporte.Transporte;
import co.edu.smartgrid.simulador.transporte.TransporteHttp;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Cada dispositivo emisor tiene su propio Outbox: el de un Macrometer (outbox/macro/MACRO-T-xxx/) y el de cada
 * FieldTerminal (outbox/terminal/CUAD-0x/). Un corte de red de un macromedidor solo afecta a su outbox.
 */
class OutboxPorDispositivoTest {

    private static final Instant T0 = Instant.parse("2025-01-01T00:00:00Z");

    @TempDir
    Path tmp;

    private ScheduledThreadPoolExecutor ejecutor;
    private RegistroEmitidos registro;

    @BeforeEach
    void preparar() {
        ejecutor = new ScheduledThreadPoolExecutor(3);
        registro = new RegistroEmitidos(tmp.resolve("registro.csv"), false);
    }

    @AfterEach
    void limpiar() {
        ejecutor.shutdownNow();
        registro.close();
    }

    private static void esperar(BooleanSupplier condicion) throws InterruptedException {
        for (int i = 0; i < 500 && !condicion.getAsBoolean(); i++) {
            Thread.sleep(10);
        }
        assertThat(condicion.getAsBoolean()).as("condición alcanzada a tiempo").isTrue();
    }

    private TelemetrySender sender(String trafo, AlmacenOutbox almacen, Transporte t, BooleanSupplier sinRed) {
        String macro = Datos.topologia().transformador(trafo).macromedidorId();
        return new TelemetrySender(trafo, 42, "c", 1000, almacen.macro(macro), t, sinRed, ejecutor, registro,
                new PoliticaReintento(5, 20), Clock.systemUTC(), new AtomicLong());
    }

    private FieldTerminal terminal(String cuadrilla, AlmacenOutbox almacen, Transporte t, BooleanSupplier sinRed) {
        return new FieldTerminal(cuadrilla, almacen.terminal(cuadrilla), t, CatalogoEventosCampo.porDefecto(),
                Datos.topologia(), sinRed, ejecutor, registro, new PoliticaReintento(5, 20), Clock.systemUTC(), 42, "c");
    }

    private static List<Datagrama> lecturas(String trafo) {
        return Datos.macrometer(trafo, 42, 0, 1).concentrar(0, T0, 30, Escenario.vacio(), 0);
    }

    @Test
    void unCorteEnUnMacromedidorNoRetieneLotesDeOtrosTransformadoresNiReportesDeCampo() throws Exception {
        AlmacenOutbox almacen = new AlmacenOutbox(tmp.resolve("outbox"));
        TransporteDePrueba transporte = new TransporteDePrueba();
        AtomicBoolean cortadoT101 = new AtomicBoolean(true);
        TelemetrySender t101 = sender("T-101", almacen, transporte, cortadoT101::get);   // MACRO-T-101 sin red
        TelemetrySender t102 = sender("T-102", almacen, transporte, () -> false);
        FieldTerminal terminal = terminal("CUAD-02", almacen, transporte, () -> false);

        t101.enviar(0, lecturas("T-101"));
        t102.enviar(0, lecturas("T-102"));
        var app = terminal.maintenanceApp();
        ReporteCampo reporte = app.reporte("k", "T-101", "SM-0002", "FUSIBLE_PRIMARIO_FUNDIDO", T0, null);
        app.submitOperation(reporte);

        // el T-102 y el terminal se entregan y vacían sus outbox; el de MACRO-T-101 conserva su lote
        esperar(() -> t102.pendientes() == 0 && terminal.pendientes() == 0);
        Thread.sleep(100);   // margen para comprobar que T-101 sigue retenido
        assertThat(t101.pendientes()).isEqualTo(1);
        assertThat(almacen.macro("MACRO-T-101").pendientes()).isEqualTo(1);
        assertThat(almacen.macro("MACRO-T-102").pendientes()).isZero();
        assertThat(almacen.terminal("CUAD-02").pendientes()).isZero();
        assertThat(transporte.datagramas()).isNotEmpty().allSatisfy(d -> assertThat(d.transformadorId()).isEqualTo("T-102"));
        assertThat(transporte.reportes).extracting(ReporteCampo::id).containsExactly(reporte.id());

        // al restablecerse la red de MACRO-T-101 se entrega su lote
        cortadoT101.set(false);
        esperar(() -> t101.pendientes() == 0);
        assertThat(transporte.datagramas().stream().filter(d -> d.transformadorId().equals("T-101"))).hasSize(9);
    }

    @Test
    void cadaDispositivoGuardaEnSuPropioDirectorio() throws Exception {
        Path base = tmp.resolve("outbox");
        AlmacenOutbox almacen = new AlmacenOutbox(base);
        TransporteDePrueba nunca = new TransporteDePrueba(Integer.MAX_VALUE);
        sender("T-101", almacen, nunca, () -> true).enviar(0, lecturas("T-101"));
        sender("T-102", almacen, nunca, () -> true).enviar(0, lecturas("T-102"));
        FieldTerminal c1 = terminal("CUAD-01", almacen, nunca, () -> true);
        FieldTerminal c3 = terminal("CUAD-03", almacen, nunca, () -> true);
        c1.maintenanceApp().submitOperation(c1.maintenanceApp().reporte("a", "T-101", null, "ACEITE_DIELECTRICO_DEGRADADO", T0, null));
        c3.maintenanceApp().submitOperation(c3.maintenanceApp().reporte("b", "T-102", null, "ACEITE_DIELECTRICO_DEGRADADO", T0, null));
        c3.maintenanceApp().submitOperation(c3.maintenanceApp().reporte("c", "T-103", null, "ACEITE_DIELECTRICO_DEGRADADO", T0, null));

        assertThat(contar(base.resolve("macro/MACRO-T-101"))).isEqualTo(1);
        assertThat(contar(base.resolve("macro/MACRO-T-102"))).isEqualTo(1);
        assertThat(contar(base.resolve("terminal/CUAD-01"))).isEqualTo(1);
        assertThat(contar(base.resolve("terminal/CUAD-03"))).isEqualTo(2);
        assertThat(c1.pendientes()).isEqualTo(1);
        assertThat(c3.pendientes()).isEqualTo(2);
    }

    @Test
    void alReiniciarCadaDispositivoRetomaSusPropiosPendientes() throws Exception {
        Path base = tmp.resolve("outbox");
        AlmacenOutbox antes = new AlmacenOutbox(base);
        TransporteDePrueba nunca = new TransporteDePrueba(Integer.MAX_VALUE);
        sender("T-101", antes, nunca, () -> true).enviar(0, lecturas("T-101"));
        FieldTerminal c4Antes = terminal("CUAD-04", antes, nunca, () -> true);
        ReporteCampo r = c4Antes.maintenanceApp().reporte("a", "T-101", null, "ACEITE_DIELECTRICO_DEGRADADO", T0, null);
        c4Antes.maintenanceApp().submitOperation(r);
        ejecutor.shutdownNow();

        // proceso nuevo: solo MACRO-T-101 y el terminal CUAD-04 tienen pendientes; los demás no reciben nada ajeno
        ejecutor = new ScheduledThreadPoolExecutor(3);
        AlmacenOutbox despues = new AlmacenOutbox(base);
        TransporteDePrueba ok = new TransporteDePrueba();
        TelemetrySender t101 = sender("T-101", despues, ok, () -> false);
        TelemetrySender t102 = sender("T-102", despues, ok, () -> false);
        FieldTerminal c4 = terminal("CUAD-04", despues, ok, () -> false);
        FieldTerminal c5 = terminal("CUAD-05", despues, ok, () -> false);
        assertThat(t101.pendientes()).isEqualTo(1);
        assertThat(t102.pendientes()).isZero();
        assertThat(c4.pendientes()).isEqualTo(1);
        assertThat(c5.pendientes()).isZero();
        t101.reanudarPendientes();
        t102.reanudarPendientes();
        c4.reanudarPendientes();
        c5.reanudarPendientes();
        esperar(() -> t101.pendientes() == 0 && c4.pendientes() == 0);
        assertThat(ok.datagramas()).hasSize(9).allSatisfy(d -> assertThat(d.transformadorId()).isEqualTo("T-101"));
        assertThat(ok.reportes).extracting(ReporteCampo::id).containsExactly(r.id());
    }

    // ---- misma regla de reintento para lotes y reportes ---------------------------------------------------------

    /** Servidor HTTP que responde con los códigos indicados, en orden, y cuenta las llamadas. */
    private static final class ServidorPrograma implements AutoCloseable {
        final HttpServer servidor;
        final AtomicInteger lotes = new AtomicInteger();
        final AtomicInteger reportes = new AtomicInteger();

        ServidorPrograma(List<Integer> codigosLote, List<Integer> codigosReporte) throws IOException {
            servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            servidor.createContext("/api/v1/datagramas/lote", ex -> responder(ex, lotes, codigosLote, true));
            servidor.createContext("/api/v1/reportes-campo", ex -> responder(ex, reportes, codigosReporte, false));
            servidor.start();
        }

        String url() {
            return "http://127.0.0.1:" + servidor.getAddress().getPort();
        }

        private void responder(HttpExchange ex, AtomicInteger contador, List<Integer> codigos, boolean esLote)
                throws IOException {
            int n = contador.getAndIncrement();
            int codigo = codigos.get(Math.min(n, codigos.size() - 1));
            byte[] cuerpo = new byte[0];
            if (codigo == 200 && esLote) {
                LoteDatagramas lote = Json.mapper().readValue(ex.getRequestBody(), LoteDatagramas.class);
                cuerpo = Json.mapper().writeValueAsBytes(new RespuestaLote(lote.loteId(),
                        lote.datagramas().stream().map(Datagrama::id).toList(), List.of(), List.of()));
            } else if (codigo == 200) {
                ReporteCampo r = Json.mapper().readValue(ex.getRequestBody(), ReporteCampo.class);
                cuerpo = Json.mapper().writeValueAsBytes(new RespuestaReporte(r.id(), "ACEPTADO", null));
            }
            ex.sendResponseHeaders(codigo, codigo == 200 ? cuerpo.length : -1);
            if (codigo == 200) {
                ex.getResponseBody().write(cuerpo);
            }
            ex.close();
        }

        @Override
        public void close() {
            servidor.stop(0);
        }
    }

    /** Envía un lote y un reporte contra el servidor y devuelve {llamadas de lote, de reporte, pendientes}. */
    private int[] enviarLoteYReporte(ServidorPrograma srv, long esperaMs) throws Exception {
        AlmacenOutbox almacen = AlmacenOutbox.enMemoria();
        try (TransporteHttp http = new TransporteHttp(srv.url())) {
            TelemetrySender s = sender("T-101", almacen, http, () -> false);
            FieldTerminal t = terminal("CUAD-01", almacen, http, () -> false);
            s.enviar(0, lecturas("T-101"));
            t.maintenanceApp().submitOperation(
                    t.maintenanceApp().reporte("k", "T-101", null, "FUSIBLE_PRIMARIO_FUNDIDO", T0, null));
            Thread.sleep(esperaMs);
            return new int[] {srv.lotes.get(), srv.reportes.get(), s.pendientes(), t.pendientes()};
        }
    }

    @Test
    void cuatroXXExceptoRequestTimeoutYTooManyRequestsEsRechazoPermanenteSinReintentos() throws Exception {
        for (int codigo : new int[] {400, 404, 415, 422}) {
            try (ServidorPrograma srv = new ServidorPrograma(List.of(codigo), List.of(codigo))) {
                int[] r = enviarLoteYReporte(srv, 300);
                assertThat(r[0]).as("llamadas de lote con %d", codigo).isEqualTo(1);
                assertThat(r[1]).as("llamadas de reporte con %d", codigo).isEqualTo(1);
                assertThat(r[2]).as("lote retirado del outbox").isZero();
                assertThat(r[3]).as("reporte retirado del outbox").isZero();
            }
        }
        registro.close();
        assertThat(Files.readAllLines(tmp.resolve("registro.csv")).stream().filter(l -> l.endsWith(",1,RECHAZADO")))
                .hasSizeGreaterThanOrEqualTo(2 * 4);
    }

    @Test
    void request408429y5xxSeReintentanHastaConfirmar() throws Exception {
        for (int codigo : new int[] {408, 429, 500, 503}) {
            try (ServidorPrograma srv = new ServidorPrograma(List.of(codigo, codigo, 200), List.of(codigo, codigo, 200))) {
                int[] r = enviarLoteYReporte(srv, 500);
                assertThat(r[0]).as("llamadas de lote con %d", codigo).isEqualTo(3);
                assertThat(r[1]).as("llamadas de reporte con %d", codigo).isEqualTo(3);
                assertThat(r[2]).isZero();
                assertThat(r[3]).isZero();
            }
        }
    }

    private static long contar(Path dir) throws IOException {
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(p -> p.getFileName().toString().endsWith(".json")).count();
        }
    }
}
