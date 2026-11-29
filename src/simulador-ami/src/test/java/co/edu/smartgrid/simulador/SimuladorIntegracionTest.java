package co.edu.smartgrid.simulador;

import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.comun.estado.ReglasEstado;
import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.LoteDatagramas;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.comun.modelo.RespuestaLote;
import co.edu.smartgrid.comun.modelo.RespuestaReporte;
import co.edu.smartgrid.comun.topologia.DispositivoSintetico;
import co.edu.smartgrid.simulador.borde.AlmacenOutbox;
import co.edu.smartgrid.simulador.registro.RegistroEmitidos;
import co.edu.smartgrid.simulador.transporte.Json;
import co.edu.smartgrid.simulador.transporte.TransporteHttp;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** Ejecuciones completas del simulador con transportes de prueba y con un servidor HTTP real del JDK. */
class SimuladorIntegracionTest {

    @TempDir
    Path tmp;

    private Simulador.Resultado correr(Opciones o, TransporteDePrueba t) throws Exception {
        return correr(o, t, AlmacenOutbox.enMemoria());
    }

    private Simulador.Resultado correr(Opciones o, co.edu.smartgrid.simulador.transporte.Transporte t,
                                       AlmacenOutbox outbox) throws Exception {
        return correr(o, t, outbox, Clock.systemUTC());
    }

    private Simulador.Resultado correr(Opciones o, co.edu.smartgrid.simulador.transporte.Transporte t,
                                       AlmacenOutbox outbox, Clock reloj) throws Exception {
        try (RegistroEmitidos reg = new RegistroEmitidos(o.archivoRegistro(), false)) {
            return new Simulador(o, Datos.topologia(), CatalogoEventosCampo.porDefecto(), t, outbox, reg,
                    reloj).ejecutar();
        }
    }

    private Opciones opciones(String... extra) {
        String[] base = {"--velocidad=0", "--duracion=300", "--espera-final=10", "--outbox=memoria",
                "--reintento-inicial-ms=5", "--reintento-max-ms=20", "--data=" + Datos.DATA,
                "--salida=" + tmp.resolve("salida")};
        String[] todos = new String[base.length + extra.length];
        System.arraycopy(base, 0, todos, 0, base.length);
        System.arraycopy(extra, 0, todos, base.length, extra.length);
        return Opciones.desdeArgs(todos);
    }

    private static Set<String> huella(List<Datagrama> ds) {
        return ds.stream().map(d -> d.id() + "|" + d.medidorId() + "|" + d.timestamp() + "|" + d.potenciaActivaKw()
                + "|" + d.energiaAcumuladaKwh() + "|" + d.voltajeRms() + "|" + d.codigoEvento())
                .collect(Collectors.toSet());
    }

    @Test
    void piloto720DispositivosCadaIntervaloYTodoQuedaConfirmado() throws Exception {
        TransporteDePrueba t = new TransporteDePrueba();
        Simulador.Resultado r = correr(opciones("--duracion=120"), t);
        assertThat(r.ticks()).isEqualTo(4);
        assertThat(t.datagramas()).hasSize(720 * 4);
        assertThat(t.lotes).hasSize(80 * 4);                                  // un lote por transformador y tick
        assertThat(r.registro().emitidos()).isEqualTo(2880);
        assertThat(r.registro().aceptados()).isEqualTo(2880);
        assertThat(r.registro().sinConfirmar()).isZero();
        assertThat(r.lotesPendientes()).isZero();
        assertThat(t.datagramas()).allSatisfy(d ->
                assertThat(Datos.topologia().admiteDispositivo(d.medidorId(), d.transformadorId())).isTrue());
    }

    @Test
    void mismaSemillaReproduceLosMismosDatos() throws Exception {
        // Reloj fijo: con el reloj real, dos corridas seguidas que cruzan un límite de segundo tienen otros instantes
        Clock reloj = Clock.fixed(java.time.Instant.parse("2027-01-15T08:00:00Z"), java.time.ZoneOffset.UTC);
        TransporteDePrueba a = new TransporteDePrueba();
        TransporteDePrueba b = new TransporteDePrueba();
        TransporteDePrueba c = new TransporteDePrueba();
        correr(opciones("--duracion=90", "--escenario=eventos-mixtos", "--semilla=7", "--corrida=r1"), a, AlmacenOutbox.enMemoria(), reloj);
        correr(opciones("--duracion=90", "--escenario=eventos-mixtos", "--semilla=7", "--corrida=r1"), b, AlmacenOutbox.enMemoria(), reloj);
        correr(opciones("--duracion=90", "--escenario=eventos-mixtos", "--semilla=8", "--corrida=r1"), c, AlmacenOutbox.enMemoria(), reloj);
        assertThat(huella(a.datagramas())).isEqualTo(huella(b.datagramas()));
        assertThat(huella(a.datagramas())).isNotEqualTo(huella(c.datagramas()));
    }

    @Test
    void factorKAgregaSinteticosAceptablesYFiltrablesSobreTransformadoresExistentes() throws Exception {
        TransporteDePrueba t = new TransporteDePrueba();
        Simulador.Resultado r = correr(opciones("--duracion=60", "--k=10"), t);
        assertThat(r.dispositivosReales()).isEqualTo(720);
        assertThat(r.dispositivosSinteticos()).isEqualTo(720 * 9);          // 720 x k en total
        List<Datagrama> ds = t.datagramas();
        long sinteticos = ds.stream().filter(d -> DispositivoSintetico.esSintetico(d.medidorId())).count();
        assertThat(sinteticos).isEqualTo(720L * 9 * 2);
        assertThat(ds.size()).isEqualTo(720 * 10 * 2);
        assertThat(ds).allSatisfy(d ->
                assertThat(Datos.topologia().admiteDispositivo(d.medidorId(), d.transformadorId())).isTrue());
        assertThat(ds.stream().map(Datagrama::id).collect(Collectors.toSet())).hasSameSizeAs(ds);   // ids únicos
    }

    @Test
    void lastGaspDeUnCircuitoLlegaDeTodosSusDispositivosYAlEstadoCorte() throws Exception {
        TransporteDePrueba t = new TransporteDePrueba();
        correr(opciones("--duracion=150", "--evento=LAST_GASP@60:MT-01+60"), t);
        Set<String> conLastGasp = t.datagramas().stream().filter(d -> d.codigoEvento().equals("LAST_GASP"))
                .map(Datagrama::medidorId).collect(Collectors.toSet());
        var esperados = Datos.topologia().transformadores().stream().filter(x -> x.circuitoId().equals("MT-01"))
                .flatMap(x -> java.util.stream.Stream.concat(x.medidorIds().stream(),
                        java.util.stream.Stream.of(x.macromedidorId())))
                .collect(Collectors.toSet());
        assertThat(conLastGasp).isEqualTo(esperados);
        var reglas = ReglasEstado.porDefecto();
        assertThat(reglas.interpretar("LAST_GASP").estado()).contains(co.edu.smartgrid.comun.modelo.EstadoOperativo.CORTE);
    }

    @Test
    void reportesDeCampoUsanCodigosDelCatalogoYReproducenElCsv() throws Exception {
        TransporteDePrueba t = new TransporteDePrueba();
        Simulador.Resultado r = correr(opciones("--duracion=90", "--evento=REPORTES_CSV@30",
                "--evento=REPORTE@60:ACEITE_DIELECTRICO_DEGRADADO:T-101"), t);
        assertThat(t.reportes).hasSize(8);
        var catalogo = CatalogoEventosCampo.porDefecto();
        assertThat(t.reportes).allSatisfy(rep -> {
            assertThat(catalogo.buscar(rep.tipoEventoCampo())).isPresent();
            assertThat(Datos.topologia().existeTransformador(rep.transformadorId())).isTrue();
        });
        ReporteCampo macro = t.reportes.stream().filter(x -> "REP-2025-1020".equals(x.referenciaExterna())).findFirst().orElseThrow();
        assertThat(macro.medidorId()).isEqualTo("MACRO-T-101");            // normalizado por comun
        assertThat(t.reportes.stream().filter(x -> x.referenciaExterna() == null)).hasSize(1);
        assertThat(r.registro().sinConfirmar()).isZero();
    }

    @Test
    void reportesDelCsvUsanElInstanteSimuladoYConservanLaFechaOriginal() throws Exception {
        TransporteDePrueba t = new TransporteDePrueba();
        correr(opciones("--duracion=90", "--inicio=2026-03-01T00:00:00Z", "--evento=REPORTES_CSV@30"), t);
        ReporteCampo fusible = t.reportes.stream().filter(x -> "REP-2025-0104".equals(x.referenciaExterna()))
                .findFirst().orElseThrow();
        assertThat(fusible.ocurridoEn()).isEqualTo(java.time.Instant.parse("2026-03-01T00:00:30Z"));
        assertThat(fusible.fechaOriginal()).isEqualTo(java.time.Instant.parse("2025-01-14T09:30:00Z"));
    }

    @Test
    void sinInicioElRelojSimuladoArrancaEnLaHoraReal() {
        var antes = java.time.Instant.now();
        var o = opciones("--duracion=30");
        assertThat(o.inicio).isBetween(antes.minusSeconds(1), java.time.Instant.now());
    }

    @Test
    void corteDeRedRetieneLosLotesDelTransformadorYLosEntregaDespues() throws Exception {
        TransporteDePrueba t = new TransporteDePrueba();
        // reloj acelerado 10x con intervalo de 1 s: el corte de 10 s simulados dura ~1 s reales
        Simulador.Resultado r = correr(opciones("--velocidad=10", "--intervalo=1", "--duracion=40",
                "--corte-red=T-101@10+10"), t);
        assertThat(r.reintentos()).isPositive();
        assertThat(r.lotesPendientes()).isZero();
        // no se pierde ninguna lectura de T-101 pese al corte (40 ticks x 9 dispositivos)
        assertThat(t.datagramas().stream().filter(d -> d.transformadorId().equals("T-101"))).hasSize(40 * 9);
        // el resto de los transformadores no se ve afectado
        assertThat(t.datagramas().stream().filter(d -> d.transformadorId().equals("T-102"))).hasSize(40 * 9);
        assertThat(r.registro().sinConfirmar()).isZero();
    }

    @Test
    void modoFraudeProduceTransformadoresConConsumoNoRegistrado() throws Exception {
        TransporteDePrueba t = new TransporteDePrueba();
        correr(opciones("--duracion=60", "--fraude=T-102"), t);
        TransporteDePrueba sin = new TransporteDePrueba();
        correr(opciones("--duracion=60"), sin);
        double conFraude = sumaMedidores(t.datagramas(), "T-102");
        double normal = sumaMedidores(sin.datagramas(), "T-102");
        assertThat(conFraude).isLessThan(normal * 0.8);
    }

    private static double sumaMedidores(List<Datagrama> ds, String trafo) {
        return ds.stream().filter(d -> d.transformadorId().equals(trafo) && d.medidorId().startsWith("SM-"))
                .mapToDouble(d -> d.potenciaActivaKw().doubleValue()).sum();
    }

    @Test
    void registroDeEmitidosTieneLasColumnasYLasLatencias() throws Exception {
        Opciones o = opciones("--duracion=60");
        correr(o, new TransporteDePrueba());
        List<String> lineas = Files.readAllLines(o.archivoRegistro());
        assertThat(lineas.get(0)).isEqualTo("id,dispositivo,codigo,emitidoEn,confirmadoEn,intentos,resultado");
        assertThat(lineas).hasSize(1 + 720 * 2);
        String[] f = lineas.get(1).split(",");
        assertThat(f).hasSize(7);
        assertThat(java.time.Instant.parse(f[4])).isAfterOrEqualTo(java.time.Instant.parse(f[3]));
        assertThat(f[5]).isEqualTo("1");
        assertThat(f[6]).isEqualTo("ACEPTADO");
    }

    @Test
    void transporteHttpHablaElContratoConUnServidorReal() throws Exception {
        List<String> rutas = new CopyOnWriteArrayList<>();
        Map<UUID, Boolean> vistos = new ConcurrentHashMap<>();
        HttpServer servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.createContext("/api/v1/datagramas/lote", ex -> {
            rutas.add(ex.getRequestMethod() + " " + ex.getRequestURI().getPath() + " " + ex.getRequestHeaders().getFirst("Content-Type"));
            LoteDatagramas lote = Json.mapper().readValue(ex.getRequestBody(), LoteDatagramas.class);
            var aceptados = new java.util.ArrayList<UUID>();
            var duplicados = new java.util.ArrayList<UUID>();
            lote.datagramas().forEach(d -> (vistos.put(d.id(), true) == null ? aceptados : duplicados).add(d.id()));
            byte[] cuerpo = Json.mapper().writeValueAsBytes(new RespuestaLote(lote.loteId(), aceptados, duplicados, List.of()));
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, cuerpo.length);
            ex.getResponseBody().write(cuerpo);
            ex.close();
        });
        servidor.createContext("/api/v1/reportes-campo", ex -> {
            rutas.add(ex.getRequestMethod() + " " + ex.getRequestURI().getPath());
            ReporteCampo r = Json.mapper().readValue(ex.getRequestBody(), ReporteCampo.class);
            byte[] cuerpo = Json.mapper().writeValueAsBytes(new RespuestaReporte(r.id(), "ACEPTADO", null));
            ex.sendResponseHeaders(200, cuerpo.length);
            ex.getResponseBody().write(cuerpo);
            ex.close();
        });
        servidor.start();
        try (TransporteHttp http = new TransporteHttp("http://127.0.0.1:" + servidor.getAddress().getPort())) {
            Simulador.Resultado r = correr(opciones("--duracion=60", "--evento=REPORTE@30:FUSIBLE_PRIMARIO_FUNDIDO:T-101"),
                    http, AlmacenOutbox.enMemoria());
            assertThat(r.registro().aceptados()).isEqualTo(720 * 2 + 1);
            assertThat(r.registro().sinConfirmar()).isZero();
            assertThat(vistos).hasSize(720 * 2);
            assertThat(rutas).contains("POST /api/v1/datagramas/lote application/json", "POST /api/v1/reportes-campo");
        } finally {
            servidor.stop(0);
        }
    }

    @Test
    void conServidorCaidoLosLotesQuedanEnElOutboxEnArchivo() throws Exception {
        Path outboxDir = tmp.resolve("outbox");
        Opciones o = opciones("--duracion=60", "--espera-final=1");
        try (TransporteHttp http = new TransporteHttp("http://127.0.0.1:1")) {   // puerto sin servicio
            Simulador.Resultado r = correr(o, http, new AlmacenOutbox(outboxDir));
            assertThat(r.lotesPendientes()).isEqualTo(80 * 2);
            assertThat(r.registro().sinConfirmar()).isEqualTo(720 * 2);
        }
        assertThat(new AlmacenOutbox(outboxDir).hayPendientesEnDisco()).isTrue();   // sobreviven al reinicio
        try (var archivos = Files.list(outboxDir.resolve("macro"))) {
            assertThat(archivos.count()).isEqualTo(80);                          // un outbox por macromedidor
        }
        assertThat(Files.readAllLines(o.archivoRegistro()).stream().filter(l -> l.endsWith("SIN_CONFIRMAR")))
                .hasSize(1440);
    }
}
