package co.edu.smartgrid.simulador;

import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.comun.topologia.Topologia;
import co.edu.smartgrid.simulador.borde.AlmacenOutbox;
import co.edu.smartgrid.simulador.registro.RegistroEmitidos;
import co.edu.smartgrid.simulador.transporte.Transporte;
import co.edu.smartgrid.simulador.transporte.TransporteArchivo;
import co.edu.smartgrid.simulador.transporte.TransporteConsola;
import co.edu.smartgrid.simulador.transporte.TransporteHttp;
import co.edu.smartgrid.simulador.transporte.TransporteIce;

import java.time.Clock;
import java.util.Locale;

public final class Main {

    private Main() { }

    public static void main(String[] args) throws Exception {
        Opciones o;
        try {
            o = Opciones.desdeArgs(args);
        } catch (IllegalArgumentException e) {
            System.err.println("Error: " + e.getMessage());
            System.err.println();
            System.err.println(Opciones.AYUDA);
            System.exit(2);
            return;
        }
        if (o.ayuda) {
            System.out.println(Opciones.AYUDA);
            return;
        }
        Topologia topologia = Topologia.cargar(o.data);
        CatalogoEventosCampo catalogo = CatalogoEventosCampo.porDefecto();
        AlmacenOutbox outbox = o.outboxEnMemoria() ? AlmacenOutbox.enMemoria() : new AlmacenOutbox(o.directorioOutbox());
        boolean reanudando = outbox.hayPendientesEnDisco();
        if (reanudando) {
            System.out.println("Hay mensajes pendientes en el outbox: cada dispositivo retoma los suyos al arrancar");
        }
        try (Transporte transporte = crearTransporte(o);
             RegistroEmitidos registro = new RegistroEmitidos(o.archivoRegistro(), reanudando)) {
            Simulador sim = new Simulador(o, topologia, catalogo, transporte, outbox, registro, Clock.systemUTC());
            System.out.printf(Locale.ROOT, "Simulando %d s (intervalo %d s, velocidad %s, k=%d, transporte=%s, semilla=%d)%n",
                    o.duracionSeg, o.intervaloSeg, o.velocidad, o.k, o.transporte, o.semilla);
            var fraude = sim.transformadoresConFraude();
            if (!fraude.isEmpty()) {
                System.out.println("Transformadores con consumo no registrado (fraude): " + fraude);
            }
            Simulador.Resultado r = sim.ejecutar();
            imprimir(r);
        }
    }

    private static Transporte crearTransporte(Opciones o) {
        return switch (o.transporte) {
            case "http" -> new TransporteHttp(o.url);
            case "ice" -> new TransporteIce(o.iceProxy);
            case "archivo" -> new TransporteArchivo(o.salida);
            default -> new TransporteConsola(System.out, o.verboso);
        };
    }

    private static void imprimir(Simulador.Resultado r) {
        var g = r.registro();
        System.out.printf(Locale.ROOT, """

                ---- Resumen ----
                corrida              : %s
                intervalos simulados : %d
                dispositivos         : %d reales + %d sintéticos
                emitidos             : %d  (%.0f/s reales de generación)
                aceptados            : %d
                duplicados           : %d
                rechazados           : %d
                sin confirmar        : %d  (en el outbox: %d lotes, %d reportes)
                reintentos de lote   : %d
                latencia emisión→ack : p50=%d ms  p95=%d ms  max=%d ms
                """, r.corrida(), r.ticks(), r.dispositivosReales(), r.dispositivosSinteticos(), g.emitidos(),
                g.emitidos() / Math.max(0.001, r.segundosReales()), g.aceptados(), g.duplicados(), g.rechazados(),
                g.sinConfirmar(), r.lotesPendientes(), r.reportesPendientes(), r.reintentos(), g.latenciaP50Ms(), g.latenciaP95Ms(),
                g.latenciaMaxMs());
    }
}
