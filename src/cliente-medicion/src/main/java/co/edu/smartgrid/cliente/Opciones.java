package co.edu.smartgrid.cliente;

import java.nio.file.Path;

/** Opciones de línea de comandos del cliente de medición (formato {@code --clave=valor}). */
public final class Opciones {

    static final String AYUDA = """
            Cliente de medición de E3 (latencia de notificación): inicia sesión con los operadores de config/usuarios.csv y
            registra cada cambio de estado que les llega.

            Uso: cliente-medicion [opciones]          (resumen: cliente-medicion resumen --recepciones=... )
              --backend=distribuido|monolito   distribuido: SSE; monolito: polling con el intervalo de la consola real
              --url=http://host:puerto         COD (distribuido, 8081) o monolito (8080)
              --salida=salidas/e3              carpeta de recepciones.csv y resumen
              --operadores=30                  cuántos operadores (de OP-01 en adelante)
              --polling-ms=N                   solo monolito; por defecto el data-polling de /consola
              --duracion=N                     segundos que corre (0 = hasta que se detenga con SIGTERM/Ctrl-C)
              --listo=archivo                  se crea cuando todos recibieron su primera vista (línea base)
              --esperados=archivo.csv          cambios esperados (causa_id,tipo_elemento,elemento) para detectar los no recibidos
              --data=data                      carpeta con circuitos.csv y transformadores.csv

            Corra el cliente en la máquina del simulador: la latencia resta el emitidoEn (reloj del simulador) al instante de
            recepción (reloj de este cliente).
            """;

    public String backend = "distribuido";
    public String url = "http://localhost:8081";
    public Path salida = Path.of("salidas/e3");
    public int operadores = 30;
    public long pollingMs = 0;
    public long duracionSeg = 0;
    public Path listo;
    public Path esperados;
    public Path data = Path.of("data");
    public boolean ayuda;

    public boolean esSse() {
        return backend.equals("distribuido");
    }

    public Path archivoRecepciones() {
        return salida.resolve("recepciones.csv");
    }

    public static Opciones desdeArgs(String... args) {
        Opciones o = new Opciones();
        boolean urlDada = false;
        for (String a : args) {
            if (a.equals("--ayuda") || a.equals("--help") || a.equals("-h")) {
                o.ayuda = true;
                continue;
            }
            if (!a.startsWith("--") || !a.contains("=")) {
                throw new IllegalArgumentException("Argumento no válido: " + a + " (use --clave=valor)");
            }
            String clave = a.substring(2, a.indexOf('='));
            String v = a.substring(a.indexOf('=') + 1);
            switch (clave) {
                case "backend" -> o.backend = v;
                case "url" -> { o.url = v; urlDada = true; }
                case "salida" -> o.salida = Path.of(v);
                case "operadores" -> o.operadores = Integer.parseInt(v);
                case "polling-ms" -> o.pollingMs = Long.parseLong(v);
                case "duracion" -> o.duracionSeg = Long.parseLong(v);
                case "listo" -> o.listo = Path.of(v);
                case "esperados" -> o.esperados = Path.of(v);
                case "data" -> o.data = Path.of(v);
                case "recepciones" -> { /* lo usa el subcomando resumen */ }
                default -> throw new IllegalArgumentException("Opción desconocida: --" + clave);
            }
        }
        if (!o.backend.equals("distribuido") && !o.backend.equals("monolito")) {
            throw new IllegalArgumentException("--backend debe ser distribuido o monolito");
        }
        if (!urlDada && o.backend.equals("monolito")) {
            o.url = "http://localhost:8080";
        }
        if (o.operadores < 1) {
            throw new IllegalArgumentException("--operadores debe ser al menos 1");
        }
        return o;
    }
}
