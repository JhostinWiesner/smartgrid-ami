package co.edu.smartgrid.cliente;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Los 30 operadores conectados a la consola: en el distribuido cada uno abre el stream SSE de {@code /api/v1/estado/stream};
 * en el monolito cada uno consulta {@code /api/v1/estado} con el mismo intervalo de polling que la consola real. Cada
 * cambio de estado recibido se registra con el id y el {@code emitidoEn} de su causa y el instante de recepción.
 */
public final class Medicion implements AutoCloseable {

    private static final Logger LOG = Logger.getLogger(Medicion.class.getName());

    private final Opciones opciones;
    private final MapaOperadores mapa;
    private final RegistroRecepciones registro;
    private final ObjectMapper json = new ObjectMapper();
    private final List<Conexion> conexiones = new ArrayList<>();
    private final ScheduledExecutorService planificador = Executors.newScheduledThreadPool(32, r -> {
        Thread t = new Thread(r, "cliente-medicion");
        t.setDaemon(true);
        return t;
    });
    private volatile boolean activo = true;
    private long pollingMs;

    private final class Conexion {
        final MapaOperadores.Operador operador;
        final SesionOperador sesion;
        final DetectorCambios detector = new DetectorCambios();

        Conexion(MapaOperadores.Operador operador, SesionOperador sesion) {
            this.operador = operador;
            this.sesion = sesion;
        }

        /** Procesa una vista recibida en {@code recibidoEn} y registra sus cambios. */
        void recibir(Instant recibidoEn, String cuerpo) {
            try {
                JsonNode vista = json.readTree(cuerpo);
                for (DetectorCambios.Cambio c : detector.procesar(vista)) {
                    String circuito = mapa.circuitoDe(c.tipoElemento(), c.elemento());
                    boolean pertenece = Objects.equals(mapa.zonaDeCircuito(circuito), operador.zona());
                    registro.registrar(operador, c, recibidoEn, pertenece);
                }
            } catch (IOException e) {
                LOG.log(Level.WARNING, "Vista ilegible para " + operador.usuario(), e);
            }
        }

        /** SSE: se mantiene abierto el stream y se reconecta si se cae. */
        void escucharSse() {
            while (activo) {
                try {
                    HttpRequest req = HttpRequest.newBuilder(sesion.uri("/api/v1/estado/stream"))
                            .header("Accept", "text/event-stream").GET().build();
                    HttpResponse<java.util.stream.Stream<String>> r =
                            sesion.http().send(req, HttpResponse.BodyHandlers.ofLines());
                    if (r.statusCode() != 200) {
                        throw new IOException("HTTP " + r.statusCode());
                    }
                    r.body().forEach(linea -> {
                        if (linea.startsWith("data:")) {
                            Instant ahora = Instant.now();   // se toma antes de interpretar el JSON
                            recibir(ahora, linea.substring(5).trim());
                        }
                    });
                } catch (IOException e) {
                    if (activo) {
                        LOG.log(Level.WARNING, "SSE de " + operador.usuario() + " caído: " + e.getMessage());
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
                if (activo) {
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
        }

        /** Polling: una consulta de la vista de estado. */
        void consultar() {
            try {
                HttpResponse<String> r = sesion.http().send(HttpRequest.newBuilder(sesion.uri("/api/v1/estado"))
                        .header("Accept", "application/json").timeout(Duration.ofSeconds(10)).GET().build(),
                        HttpResponse.BodyHandlers.ofString());
                Instant ahora = Instant.now();
                if (r.statusCode() == 200) {
                    recibir(ahora, r.body());
                } else {
                    LOG.warning("HTTP " + r.statusCode() + " consultando el estado como " + operador.usuario());
                }
            } catch (IOException e) {
                LOG.warning("Consulta fallida de " + operador.usuario() + ": " + e.getMessage());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    public Medicion(Opciones opciones, MapaOperadores mapa, RegistroRecepciones registro) {
        this.opciones = opciones;
        this.mapa = mapa;
        this.registro = registro;
    }

    /** Inicia sesión con cada operador y arranca la escucha (SSE) o el polling. */
    public void iniciar() throws IOException, InterruptedException {
        for (MapaOperadores.Operador op : mapa.operadores()) {
            SesionOperador sesion = new SesionOperador(opciones.url);
            sesion.iniciar(op.usuario(), op.clave());
            conexiones.add(new Conexion(op, sesion));
        }
        LOG.info(conexiones.size() + " operadores con sesión iniciada en " + opciones.url);
        if (opciones.esSse()) {
            for (Conexion c : conexiones) {
                Thread t = new Thread(c::escucharSse, "sse-" + c.operador.usuario());
                t.setDaemon(true);
                t.start();
            }
        } else {
            pollingMs = opciones.pollingMs > 0 ? opciones.pollingMs : conexiones.get(0).sesion.pollingDeLaConsola();
            LOG.info("Polling cada " + pollingMs + " ms (el de la consola real)");
            for (Conexion c : conexiones) {
                // cada navegador arranca en un momento distinto: desfase aleatorio dentro del intervalo
                long desfase = ThreadLocalRandom.current().nextLong(pollingMs);
                planificador.scheduleAtFixedRate(c::consultar, desfase, pollingMs, TimeUnit.MILLISECONDS);
            }
        }
    }

    /** True cuando todos los operadores ya recibieron su primera vista (la línea base). */
    public boolean lineaBaseLista() {
        return !conexiones.isEmpty() && conexiones.stream().allMatch(c -> c.detector.tieneLineaBase());
    }

    public long pollingMs() {
        return pollingMs;
    }

    @Override
    public void close() {
        activo = false;
        planificador.shutdownNow();
    }
}
