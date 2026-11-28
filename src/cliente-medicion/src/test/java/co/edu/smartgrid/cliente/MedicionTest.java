package co.edu.smartgrid.cliente;

import co.edu.smartgrid.comun.modelo.Circuito;
import co.edu.smartgrid.comun.topologia.Topologia;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * El cliente de medición contra un backend de mentira (HTTP): inicio de sesión con CSRF, línea base, un cambio nuevo que
 * llega a todos los operadores de la zona y a ninguno de otra, por polling y por SSE.
 */
class MedicionTest {

    private static final String CAUSA = "11111111-1111-1111-1111-111111111111";

    private Topologia topologia;
    private MapaOperadores mapa;
    private HttpServer servidor;
    /** transformador → {estado, causaId, emitidoEn}; vacío = sin cambios. */
    private final Map<String, String[]> estados = new ConcurrentHashMap<>();
    private final CountDownLatch cambio = new CountDownLatch(1);
    private volatile String csrfRecibido = "";
    @TempDir
    Path tmp;

    @BeforeEach
    void preparar() throws IOException {
        topologia = Topologia.cargar(Path.of(System.getProperty("data.dir", "data")));
        mapa = new MapaOperadores(topologia, 30);
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        servidor.createContext("/login", this::login);
        servidor.createContext("/consola", ex -> responder(ex, 200, "text/html", "<div data-polling=\"150\"></div>"));
        servidor.createContext("/api/v1/estado/stream", this::sse);
        servidor.createContext("/api/v1/estado", ex -> responder(ex, 200, "application/json", vista(usuario(ex))));
        servidor.start();
    }

    @AfterEach
    void cerrar() {
        servidor.stop(0);
    }

    private String url() {
        return "http://127.0.0.1:" + servidor.getAddress().getPort();
    }

    // ---- backend de mentira --------------------------------------------------------------------------------------

    private void login(HttpExchange ex) throws IOException {
        if (ex.getRequestMethod().equals("GET")) {
            responder(ex, 200, "text/html", "<form><input type=\"hidden\" name=\"_csrf\" value=\"tok-123\"/></form>");
            return;
        }
        String cuerpo = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        csrfRecibido = cuerpo.contains("_csrf=tok-123") ? "ok" : "falta";
        String usuario = cuerpo.replaceAll(".*username=([^&]+).*", "$1");
        boolean valido = cuerpo.contains("password=" + usuario + "-dev");
        ex.getResponseHeaders().add("Location", valido ? "/" : "/login?error");
        if (valido) {
            ex.getResponseHeaders().add("Set-Cookie", "JSESSIONID=" + usuario + "; Path=/");
        }
        ex.sendResponseHeaders(302, -1);
        ex.close();
    }

    private static String usuario(HttpExchange ex) {
        String cookie = ex.getRequestHeaders().getFirst("Cookie");
        return cookie == null ? "" : cookie.replace("JSESSIONID=", "");
    }

    private String vista(String usuario) {
        MapaOperadores.Operador op = mapa.operadores().stream().filter(o -> o.usuario().equals(usuario)).findFirst().orElseThrow();
        Circuito c = topologia.circuito(op.circuitoId());
        StringBuilder trafos = new StringBuilder();
        for (String tid : c.transformadorIds()) {
            String[] e = estados.get(tid);
            if (trafos.length() > 0) {
                trafos.append(',');
            }
            trafos.append(String.format("{\"id\":\"%s\",\"estado\":\"%s\",\"causaId\":%s,\"causaEmitidoEn\":%s}", tid,
                    e == null ? "NORMAL" : e[0], e == null ? "null" : "\"" + e[1] + "\"",
                    e == null ? "null" : "\"" + e[2] + "\""));
        }
        return String.format("{\"alcance\":\"OPERADOR\",\"usuario\":\"%s\",\"circuitos\":[{\"id\":\"%s\",\"estado\":\"NORMAL\","
                + "\"causaId\":null,\"causaEmitidoEn\":null,\"transformadores\":[%s]}]}", usuario, c.id(), trafos);
    }

    private void sse(HttpExchange ex) throws IOException {
        String usuario = usuario(ex);
        ex.getResponseHeaders().add("Content-Type", "text/event-stream");
        ex.sendResponseHeaders(200, 0);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(("event:estado\ndata:" + vista(usuario) + "\n\n").getBytes(StandardCharsets.UTF_8));
            os.flush();
            cambio.await(20, TimeUnit.SECONDS);
            os.write(("event:estado\ndata:" + vista(usuario) + "\n\n").getBytes(StandardCharsets.UTF_8));
            os.flush();
            Thread.sleep(2000);
        } catch (InterruptedException | IOException e) {
            // el cliente cerró
        }
    }

    private static void responder(HttpExchange ex, int codigo, String tipo, String cuerpo) throws IOException {
        byte[] b = cuerpo.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", tipo);
        ex.sendResponseHeaders(codigo, b.length);
        ex.getResponseBody().write(b);
        ex.close();
    }

    private static void esperar(String que, BooleanSupplier condicion) throws InterruptedException {
        long limite = System.currentTimeMillis() + 15_000;
        while (!condicion.getAsBoolean()) {
            if (System.currentTimeMillis() > limite) {
                throw new AssertionError("Tiempo agotado: " + que);
            }
            Thread.sleep(50);
        }
    }

    private List<String[]> filas(Path csv) throws IOException {
        List<String> l = Files.readAllLines(csv);
        List<String[]> r = new ArrayList<>();
        for (String x : l.subList(1, l.size())) {
            r.add(x.split(",(?=(?:[^\"]*\"[^\"]*\")*[^\"]*$)"));
        }
        return r;
    }

    private void medir(String backend) throws Exception {
        Opciones o = Opciones.desdeArgs("--backend=" + backend, "--url=" + url(), "--salida=" + tmp, "--operadores=30");
        long operadoresMt01 = mapa.operadoresDe("MT-01").size();
        assertThat(operadoresMt01).isGreaterThan(1);
        try (RegistroRecepciones registro = new RegistroRecepciones(o.archivoRecepciones());
             Medicion m = new Medicion(o, mapa, registro)) {
            m.iniciar();
            esperar("línea base de los 30 operadores", m::lineaBaseLista);
            if (!o.esSse()) {
                assertThat(m.pollingMs()).as("el polling sale del data-polling de la consola").isEqualTo(150);
            }
            // un cambio nuevo en T-101 (circuito MT-01), causado por un datagrama emitido hace 40 ms
            Instant emitido = Instant.now().minusMillis(40);
            estados.put("T-101", new String[] {"CORTE", CAUSA, emitido.toString()});
            cambio.countDown();
            esperar("recepción por los operadores de MT-01",
                    () -> { try { return filas(o.archivoRecepciones()).size() >= operadoresMt01; } catch (IOException e) { return false; } });
            Thread.sleep(400);   // margen para detectar recepciones de más
        }

        List<String[]> filas = filas(o.archivoRecepciones());
        assertThat(csrfRecibido).isEqualTo("ok");
        assertThat(filas).hasSize((int) operadoresMt01);   // una por operador de la zona, ninguna de otras zonas
        for (String[] f : filas) {
            assertThat(f[2]).isEqualTo("MT-01");            // circuito del operador
            assertThat(f[3]).isEqualTo("TRANSFORMADOR");
            assertThat(f[4]).isEqualTo("T-101");
            assertThat(f[5]).isEqualTo("CORTE");
            assertThat(f[6]).isEqualTo(CAUSA);
            assertThat(Long.parseLong(f[9])).isGreaterThanOrEqualTo(40);
            assertThat(f[10]).isEqualTo("true");
        }
        Resumen.Resultado r = Resumen.calcular(o.archivoRecepciones(), null, mapa);
        assertThat(r.porcentajeZonaNotificada()).isEqualTo(100.0);
        assertThat(r.recibidosEnOtrasZonas()).isZero();
        assertThat(r.latenciaP50Ms()).isGreaterThanOrEqualTo(40);
    }

    @Test
    void elMonolitoSeConsultaPorPollingConElIntervaloDeLaConsola() throws Exception {
        medir("monolito");
    }

    @Test
    void elDistribuidoSeEscuchaPorSse() throws Exception {
        medir("distribuido");
    }

    @Test
    void unaClaveInvalidaSeRechaza() {
        SesionOperador s = new SesionOperador(url());
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> s.iniciar("op01", "mala")).isInstanceOf(IOException.class);
    }
}
