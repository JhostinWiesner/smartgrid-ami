package co.edu.smartgrid.cliente;

import co.edu.smartgrid.comun.topologia.Topologia;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.logging.Logger;

/** Punto de entrada: {@code cliente-medicion [opciones]} mide; {@code cliente-medicion resumen --recepciones=...} resume. */
public final class Main {

    private static final Logger LOG = Logger.getLogger(Main.class.getName());

    private Main() { }

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equals("resumen")) {
            resumen(Arrays.copyOfRange(args, 1, args.length));
            return;
        }
        Opciones o;
        try {
            o = Opciones.desdeArgs(args);
        } catch (IllegalArgumentException e) {
            System.err.println("Error: " + e.getMessage());
            System.err.println(Opciones.AYUDA);
            System.exit(2);
            return;
        }
        if (o.ayuda) {
            System.out.println(Opciones.AYUDA);
            return;
        }
        Topologia topologia = Topologia.cargar(o.data);
        MapaOperadores mapa = new MapaOperadores(topologia, o.operadores);
        try (RegistroRecepciones registro = new RegistroRecepciones(o.archivoRecepciones());
             Medicion medicion = new Medicion(o, mapa, registro)) {
            medicion.iniciar();
            Runtime.getRuntime().addShutdownHook(new Thread(() -> terminar(o, mapa), "resumen-final"));
            esperarLineaBase(o, medicion);
            LOG.info("Midiendo (" + o.backend + ", " + mapa.operadores().size() + " operadores); recepciones en "
                    + o.archivoRecepciones());
            long fin = o.duracionSeg > 0 ? System.currentTimeMillis() + o.duracionSeg * 1000 : Long.MAX_VALUE;
            while (System.currentTimeMillis() < fin) {
                Thread.sleep(500);
            }
        }
    }

    private static void esperarLineaBase(Opciones o, Medicion medicion) throws IOException, InterruptedException {
        long limite = System.currentTimeMillis() + 60_000;
        while (!medicion.lineaBaseLista()) {
            if (System.currentTimeMillis() > limite) {
                throw new IOException("Los operadores no recibieron su primera vista en 60 s");
            }
            Thread.sleep(100);
        }
        if (o.listo != null) {
            if (o.listo.getParent() != null) {
                Files.createDirectories(o.listo.getParent());
            }
            Files.writeString(o.listo, "listo\n");
        }
        LOG.info("Línea base recibida por todos los operadores");
    }

    private static void terminar(Opciones o, MapaOperadores mapa) {
        try {
            Resumen.Resultado r = Resumen.calcular(o.archivoRecepciones(), o.esperados, mapa);
            Resumen.escribir(r, o.salida);
            System.out.println("---- Resumen E3 ----");
            Resumen.aClaves(r).forEach((k, v) -> System.out.printf("%-28s: %s%n", k, v));
        } catch (IOException | RuntimeException e) {
            System.err.println("No se pudo resumir: " + e);
        }
    }

    private static void resumen(String[] args) throws IOException {
        Path recepciones = null;
        Path esperados = null;
        Path data = Path.of("data");
        Path salida = null;
        for (String a : args) {
            String v = a.substring(a.indexOf('=') + 1);
            if (a.startsWith("--recepciones=")) {
                recepciones = Path.of(v);
            } else if (a.startsWith("--esperados=")) {
                esperados = Path.of(v);
            } else if (a.startsWith("--data=")) {
                data = Path.of(v);
            } else if (a.startsWith("--salida=")) {
                salida = Path.of(v);
            } else {
                throw new IllegalArgumentException("Opción desconocida: " + a);
            }
        }
        if (recepciones == null) {
            throw new IllegalArgumentException("Falta --recepciones=archivo.csv");
        }
        MapaOperadores mapa = new MapaOperadores(Topologia.cargar(data), 30);
        Resumen.Resultado r = Resumen.calcular(recepciones, esperados, mapa);
        Resumen.escribir(r, salida != null ? salida : recepciones.toAbsolutePath().getParent());
        Resumen.aClaves(r).forEach((k, v) -> System.out.printf("%-28s: %s%n", k, v));
    }
}
