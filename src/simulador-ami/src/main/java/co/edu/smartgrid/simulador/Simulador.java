package co.edu.smartgrid.simulador;

import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.comun.modelo.Dispositivo;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.comun.modelo.Transformador;
import co.edu.smartgrid.comun.topologia.CargadorEventosCuadrillas;
import co.edu.smartgrid.comun.topologia.DispositivoSintetico;
import co.edu.smartgrid.comun.topologia.Topologia;
import co.edu.smartgrid.simulador.borde.FieldTerminal;
import co.edu.smartgrid.simulador.borde.Macrometer;
import co.edu.smartgrid.simulador.borde.AlmacenOutbox;
import co.edu.smartgrid.simulador.borde.PoliticaReintento;
import co.edu.smartgrid.simulador.borde.SmartMeter;
import co.edu.smartgrid.simulador.borde.TelemetrySender;
import co.edu.smartgrid.simulador.escenario.Escenario;
import co.edu.smartgrid.simulador.generacion.Corrida;
import co.edu.smartgrid.simulador.generacion.Ids;
import co.edu.smartgrid.simulador.registro.RegistroEmitidos;
import co.edu.smartgrid.simulador.transporte.Transporte;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Orquestador del simulador. Cada transformador es un nodo de borde: sus {@link SmartMeter} entregan sus
 * lecturas al {@link Macrometer}, que las concentra; el {@link TelemetrySender} del transformador las envía en
 * lotes a través del {@link Outbox}. {@link MaintenanceApp} emite los reportes de campo. El reloj simulado avanza
 * con un {@link ScheduledExecutorService}.
 */
public final class Simulador {

    private static final Logger LOG = Logger.getLogger(Simulador.class.getName());

    /** Resultado de una ejecución. */
    public record Resultado(String corrida, long ticks, int dispositivosReales, int dispositivosSinteticos,
                            long reintentos, int lotesPendientes, int reportesPendientes,
                            RegistroEmitidos.Resumen registro, double segundosReales) { }

    private final Opciones opciones;
    private final Topologia topologia;
    private final CatalogoEventosCampo catalogo;
    private final Transporte transporte;
    private final AlmacenOutbox almacen;
    private final RegistroEmitidos registro;
    private final Clock reloj;

    public Simulador(Opciones opciones, Topologia topologia, CatalogoEventosCampo catalogo, Transporte transporte,
                     AlmacenOutbox almacen, RegistroEmitidos registro, Clock reloj) {
        this.opciones = opciones;
        this.topologia = topologia;
        this.catalogo = catalogo;
        this.transporte = transporte;
        this.almacen = almacen;
        this.registro = registro;
        this.reloj = reloj;
    }

    public Resultado ejecutar() throws InterruptedException {
        long t0 = System.nanoTime();
        String corrida = Corrida.resolver(opciones.salida, opciones.corrida);
        Escenario escenario = Escenario.construir(topologia, catalogo, opciones.cuadrillas, opciones.eventos,
                opciones.cortes);
        Set<String> conFraude = elegirFraude();
        AtomicLong offsetActual = new AtomicLong(0);       // reloj simulado (s desde el inicio)
        AtomicLong reintentos = new AtomicLong();
        PoliticaReintento politica = new PoliticaReintento(opciones.reintentoInicialMs, opciones.reintentoMaxMs);

        ScheduledThreadPoolExecutor envio = new ScheduledThreadPoolExecutor(opciones.hilosEnvio);
        envio.setRemoveOnCancelPolicy(true);
        ExecutorService trabajo = Executors.newFixedThreadPool(opciones.hilos);
        ScheduledExecutorService relojSim = Executors.newSingleThreadScheduledExecutor();

        Map<String, Macrometer> macros = new LinkedHashMap<>();
        Map<String, TelemetrySender> senders = new LinkedHashMap<>();
        int reales = 0;
        int sinteticos = 0;
        for (Transformador t : topologia.transformadores()) {
            double fraude = conFraude.contains(t.id()) ? opciones.fraudeFraccion : 0.0;
            List<SmartMeter> medidores = new ArrayList<>();
            for (String id : t.medidorIds()) {
                Dispositivo d = topologia.dispositivo(id).orElseThrow();
                medidores.add(new SmartMeter(id, t.id(), t.circuitoId(), d.tipoUsuario(), false, opciones.semilla, fraude));
            }
            List<SmartMeter> sinteticosDeT = new ArrayList<>();
            // k-1 copias de los 9 dispositivos del transformador: en total 720 x k dispositivos
            int sinteticosPorTransformador = (medidores.size() + 1) * (opciones.k - 1);
            for (int n = 1; n <= sinteticosPorTransformador; n++) {
                Dispositivo base = topologia.dispositivo(medidores.get((n - 1) % medidores.size()).id()).orElseThrow();
                sinteticosDeT.add(new SmartMeter(DispositivoSintetico.id(t.id(), n), t.id(), t.circuitoId(),
                        base.tipoUsuario(), true, opciones.semilla, 0.0));
            }
            reales += medidores.size() + 1;
            sinteticos += sinteticosDeT.size();
            Macrometer macro = new Macrometer(t.macromedidorId(), t.id(), t.circuitoId(), medidores, sinteticosDeT,
                    opciones.perdidasTecnicas, opciones.semilla, corrida, reloj);
            macros.put(t.id(), macro);
            senders.put(t.id(), new TelemetrySender(t.id(), opciones.semilla, corrida, opciones.tamanoLote,
                    almacen.macro(t.macromedidorId()), transporte,
                    () -> escenario.sinRed(t.macromedidorId(), offsetActual.get()), envio, registro, politica, reloj,
                    reintentos));
        }
        // un FieldTerminal por cuadrilla configurada (con su MaintenanceApp y su Outbox); no se descubren carpetas
        Map<String, FieldTerminal> terminales = new LinkedHashMap<>();
        for (String cuadrilla : opciones.cuadrillas) {
            terminales.put(cuadrilla, new FieldTerminal(cuadrilla, almacen.terminal(cuadrilla), transporte, catalogo,
                    topologia, () -> escenario.sinRedTerminal(cuadrilla, offsetActual.get()), envio, registro,
                    politica, reloj, opciones.semilla, corrida));
        }

        // reinicio: cada dispositivo retoma los pendientes de su propio outbox
        senders.values().forEach(TelemetrySender::reanudarPendientes);
        terminales.values().forEach(FieldTerminal::reanudarPendientes);
        for (String enDisco : almacen.terminalesEnDisco()) {
            if (!terminales.containsKey(enDisco)) {
                LOG.warning("Hay un outbox de terminal para " + enDisco + ", que no está en --cuadrillas: se ignora");
            }
        }

        long totalTicks = opciones.duracionSeg / opciones.intervaloSeg;
        AtomicLong tick = new AtomicLong();
        CountDownLatch fin = new CountDownLatch(1);
        AtomicReference<ScheduledFuture<?>> futuro = new AtomicReference<>();
        Runnable paso = () -> {
            long i = tick.getAndIncrement();
            try {
                if (i >= totalTicks) {
                    futuro.get().cancel(false);
                    fin.countDown();
                    return;
                }
                procesarTick(i, escenario, macros, senders, trabajo, terminales, offsetActual);
            } catch (Throwable e) {
                LOG.log(Level.SEVERE, "Fallo en el tick " + i, e);
                futuro.get().cancel(false);
                fin.countDown();
            }
        };
        long periodoNs = opciones.velocidad == 0 ? 1
                : Math.max(1, (long) (opciones.intervaloSeg * 1_000_000_000.0 / opciones.velocidad));
        futuro.set(relojSim.scheduleAtFixedRate(paso, 0, periodoNs, TimeUnit.NANOSECONDS));
        fin.await();
        double segundosGeneracion = (System.nanoTime() - t0) / 1e9;

        // esperar las confirmaciones pendientes (o el tiempo máximo)
        long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(opciones.esperaFinalSeg);
        while ((pendientesLotes(senders) > 0 || pendientesReportes(terminales) > 0) && System.nanoTime() < limite) {
            Thread.sleep(50);
        }
        relojSim.shutdownNow();
        trabajo.shutdownNow();
        envio.shutdownNow();
        envio.awaitTermination(5, TimeUnit.SECONDS);
        return new Resultado(corrida, Math.min(tick.get(), totalTicks), reales, sinteticos, reintentos.get(),
                pendientesLotes(senders), pendientesReportes(terminales), registro.resumen(), segundosGeneracion);
    }

    private static int pendientesReportes(Map<String, FieldTerminal> terminales) {
        return terminales.values().stream().mapToInt(FieldTerminal::pendientes).sum();
    }

    private static int pendientesLotes(Map<String, TelemetrySender> senders) {
        return senders.values().stream().mapToInt(TelemetrySender::pendientes).sum();
    }

    private void procesarTick(long i, Escenario escenario, Map<String, Macrometer> macros,
                              Map<String, TelemetrySender> senders, ExecutorService trabajo,
                              Map<String, FieldTerminal> terminales, AtomicLong offsetActual) throws Exception {
        long offset = i * opciones.intervaloSeg;
        Instant ts = opciones.inicio.plusSeconds(offset);
        offsetActual.set(offset);
        List<Callable<Void>> tareas = new ArrayList<>();
        for (Map.Entry<String, Macrometer> e : macros.entrySet()) {
            tareas.add(() -> {
                var datagramas = e.getValue().concentrar(i, ts, opciones.intervaloSeg, escenario, offset);
                if (!datagramas.isEmpty()) {
                    senders.get(e.getKey()).enviar(i, datagramas);
                }
                return null;
            });
        }
        for (var f : trabajo.invokeAll(tareas)) {
            f.get();   // propaga errores
        }
        for (Escenario.Evento ev : escenario.reportesEn(offset, opciones.intervaloSeg)) {
            if (ev.tipo() == Escenario.Tipo.REPORTES_CSV) {
                List<ReporteCampo> csv = CargadorEventosCuadrillas.cargar(
                        opciones.data.resolve("eventos_cuadrillas.csv"), catalogo, topologia);
                for (ReporteCampo r : csv) {
                    var app = terminal(terminales, r.cuadrillaId()).maintenanceApp();
                    app.submitOperation(app.reporteDeCsv(r, ts));
                }
            } else {
                String clave = "evento:" + ev.inicioSeg() + ":" + ev.codigoCampo() + ":" + ev.transformadorId();
                String cuadrilla = ev.cuadrillaId() != null ? ev.cuadrillaId() : opciones.cuadrillas.get(
                        Math.floorMod(Ids.aleatorio(opciones.semilla, clave).nextInt(), opciones.cuadrillas.size()));
                var app = terminal(terminales, cuadrilla).maintenanceApp();
                app.submitOperation(app.reporte(clave, ev.transformadorId(), ev.medidorId(), ev.codigoCampo(), ts, null));
            }
        }
    }

    private static FieldTerminal terminal(Map<String, FieldTerminal> terminales, String cuadrillaId) {
        FieldTerminal t = terminales.get(cuadrillaId);
        if (t == null) {
            throw new IllegalArgumentException("Cuadrilla no configurada: " + cuadrillaId + " (--cuadrillas)");
        }
        return t;
    }

    /** Transformadores con consumo no registrado: lista explícita o N elegidos con la semilla. */
    private Set<String> elegirFraude() {
        String f = opciones.fraude.trim();
        Set<String> out = new TreeSet<>();
        if (f.isEmpty()) {
            return out;
        }
        if (f.matches("\\d+")) {
            List<String> ids = new ArrayList<>(topologia.transformadores().stream().map(Transformador::id).toList());
            java.util.Collections.shuffle(ids, new Random(opciones.semilla));
            out.addAll(ids.subList(0, Math.min(Integer.parseInt(f), ids.size())));
        } else {
            for (String id : f.split(",")) {
                if (!topologia.existeTransformador(id.trim())) {
                    throw new IllegalArgumentException("--fraude: transformador inexistente: " + id);
                }
                out.add(id.trim());
            }
        }
        return out;
    }

    /** Transformadores que quedaron marcados con fraude (para informar al usuario). */
    public Set<String> transformadoresConFraude() {
        return elegirFraude();
    }
}
