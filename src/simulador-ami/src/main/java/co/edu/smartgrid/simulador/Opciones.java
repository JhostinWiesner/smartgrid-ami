package co.edu.smartgrid.simulador;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Parámetros del simulador (línea de comandos {@code --clave=valor}; ver {@link #AYUDA}). */
public final class Opciones {

    public static final String AYUDA = """
            Simulador AMI. Uso: --clave=valor (las claves repetibles pueden darse varias veces)

              --data=data               directorio con los CSV de topología
              --semilla=42              semilla de los valores generados (misma semilla => mismos valores)
              --corrida=<id>            identificador de corrida; con la semilla forma los ids. Si no se da, se
                                        reutiliza la de <salida>/corrida.txt o se genera una nueva y se guarda
              --velocidad=1             aceleración: 1 = tiempo real, 10 = 10x, 0 = lo más rápido posible
              --intervalo=30            segundos simulados entre lecturas
              --duracion=300            duración en segundos SIMULADOS (real = duracion / velocidad)
              --inicio=<instante UTC>   instante simulado inicial; por defecto el instante real de arranque
                                        (ej. 2025-01-01T00:00:00Z para reproducir una corrida)
              --k=1                     factor de escala: k=10 => 10x los dispositivos (720 x k en total)
              --lote=1000               tamaño máximo de lote (datagramas; el contrato admite hasta 1000)
              --transporte=consola      consola | archivo | http | ice
              --url=http://localhost:8080     base del endpoint (transporte http)
              --ice-proxy=TelemetryIngestor:tcp -h localhost -p 10000   proxy Ice (transporte ice)
              --salida=simulador-salida directorio de salidas (archivo, outbox, registro)
              --outbox=<dir>|memoria    por defecto <salida>/outbox (macro/<MACRO-T-xxx>/ y terminal/<CUAD-0x>/)
              --registro=<archivo>      por defecto <salida>/registro-emitidos.csv
              --escenario=normal        normal | lastgasp-circuito | eventos-mixtos | fraude | corte-red | reportes | corte-terminal
              --evento=TIPO@seg[:arg][+dur]   repetible. LAST_GASP@60:MT-01+120, OVERLOAD@30:T-101,
                                        VOLTAGE_SAG@30:SM-0001, TAMPER_ALARM@30:SM-0010,
                                        REPORTE@30:FUSIBLE_PRIMARIO_FUNDIDO:T-101[:SM-0002][:CUAD-03], REPORTES_CSV@30
              --evento=CORTE_TERMINAL@seg:CUAD-03+dur   deja sin red al terminal de campo de esa cuadrilla
              --cuadrillas=CUAD-01,...  terminales de campo (uno por cuadrilla; por defecto CUAD-01..CUAD-05)
              --corte-red=obj,obj@ini+dur     repetible. Macromedidores sin red (T-101, MACRO-T-101 o MT-01)
              --fraude=T-102,T-115|N    transformadores con consumo no registrado (lista o cantidad aleatoria)
              --fraude-fraccion=0.30    fracción del consumo que los medidores no registran
              --perdidas-tecnicas=0.033 pérdidas técnicas del macromedidor
              --hilos=<n>               hilos de generación (por defecto: núcleos)
              --hilos-envio=4           hilos de envío y reintentos
              --reintento-inicial-ms=500 --reintento-max-ms=30000   backoff exponencial
              --espera-final=30         segundos reales de espera a las confirmaciones al terminar
              --verboso                 (consola) imprime el JSON completo
            """;

    public Path data = Path.of("data");
    public long semilla = 42;
    public String corrida;
    public double velocidad = 1;
    public int intervaloSeg = 30;
    public long duracionSeg = 300;
    /** Por defecto, el instante real de arranque (UTC, a segundos): con velocidad=1 el reloj simulado es la hora real. */
    public Instant inicio = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
    public int k = 1;
    public int tamanoLote = 1000;
    public String transporte = "consola";
    public String url = "http://localhost:8080";
    public String iceProxy = "TelemetryIngestor:tcp -h localhost -p 10000";
    public Path salida = Path.of("simulador-salida");
    public String outbox;
    public Path registro;
    public String escenario = "normal";
    public final List<String> eventos = new ArrayList<>();
    public final List<String> cortes = new ArrayList<>();
    public List<String> cuadrillas = new ArrayList<>(List.of("CUAD-01", "CUAD-02", "CUAD-03", "CUAD-04", "CUAD-05"));
    public String fraude = "";
    public double fraudeFraccion = 0.30;
    public double perdidasTecnicas = 0.033;
    public int hilos = Runtime.getRuntime().availableProcessors();
    public int hilosEnvio = 4;
    public long reintentoInicialMs = 500;
    public long reintentoMaxMs = 30_000;
    public long esperaFinalSeg = 30;
    public boolean verboso;
    public boolean ayuda;

    public static Opciones desdeArgs(String... args) {
        Opciones o = new Opciones();
        for (String arg : args) {
            if (arg.equals("--ayuda") || arg.equals("--help") || arg.equals("-h")) {
                o.ayuda = true;
                continue;
            }
            if (arg.equals("--verboso")) {
                o.verboso = true;
                continue;
            }
            if (!arg.startsWith("--") || !arg.contains("=")) {
                throw new IllegalArgumentException("Argumento no válido: " + arg + " (use --clave=valor)");
            }
            String clave = arg.substring(2, arg.indexOf('='));
            String v = arg.substring(arg.indexOf('=') + 1);
            try {
                switch (clave) {
                    case "data" -> o.data = Path.of(v);
                    case "semilla" -> o.semilla = Long.parseLong(v);
                    case "corrida" -> o.corrida = v;
                    case "velocidad" -> o.velocidad = Double.parseDouble(v);
                    case "intervalo" -> o.intervaloSeg = Integer.parseInt(v);
                    case "duracion" -> o.duracionSeg = Long.parseLong(v);
                    case "inicio" -> o.inicio = Instant.parse(v);
                    case "k" -> o.k = Integer.parseInt(v);
                    case "lote" -> o.tamanoLote = Integer.parseInt(v);
                    case "transporte" -> o.transporte = v;
                    case "url" -> o.url = v;
                    case "ice-proxy" -> o.iceProxy = v;
                    case "salida" -> o.salida = Path.of(v);
                    case "outbox" -> o.outbox = v;
                    case "registro" -> o.registro = Path.of(v);
                    case "escenario" -> o.escenario = v;
                    case "evento" -> o.eventos.add(v);
                    case "corte-red" -> o.cortes.add(v);
                    case "cuadrillas" -> o.cuadrillas = new ArrayList<>(List.of(v.split(",")));
                    case "fraude" -> o.fraude = v;
                    case "fraude-fraccion" -> o.fraudeFraccion = Double.parseDouble(v);
                    case "perdidas-tecnicas" -> o.perdidasTecnicas = Double.parseDouble(v);
                    case "hilos" -> o.hilos = Integer.parseInt(v);
                    case "hilos-envio" -> o.hilosEnvio = Integer.parseInt(v);
                    case "reintento-inicial-ms" -> o.reintentoInicialMs = Long.parseLong(v);
                    case "reintento-max-ms" -> o.reintentoMaxMs = Long.parseLong(v);
                    case "espera-final" -> o.esperaFinalSeg = Long.parseLong(v);
                    default -> throw new IllegalArgumentException("Opción desconocida: --" + clave);
                }
            } catch (NumberFormatException | java.time.format.DateTimeParseException e) {
                throw new IllegalArgumentException("Valor no válido en " + arg + ": " + e.getMessage(), e);
            }
        }
        o.aplicarEscenario();
        o.validar();
        return o;
    }

    /** Agrega a las opciones los eventos del escenario predefinido (se suman a los explícitos). */
    private void aplicarEscenario() {
        switch (escenario) {
            case "normal" -> { }
            case "lastgasp-circuito" -> eventos.add("LAST_GASP@30:MT-01+120");
            case "eventos-mixtos" -> {
                eventos.add("OVERLOAD@30:T-101");
                eventos.add("VOLTAGE_SAG@60:T-102");
                eventos.add("TAMPER_ALARM@90:SM-0010");
                eventos.add("REPORTES_CSV@120");
                eventos.add("LAST_GASP@150:MT-02+60");
            }
            case "fraude" -> {
                if (fraude.isEmpty()) {
                    fraude = "3";
                }
            }
            case "corte-red" -> cortes.add("T-101,T-102,T-103@60+120");
            case "corte-terminal" -> {
                // el terminal CUAD-03 pierde la red de 60 s a 180 s; durante el corte emite un reporte de fraude
                eventos.add("CORTE_TERMINAL@60:CUAD-03+120");
                eventos.add("REPORTE@90:DERIVACION_CLANDESTINA_BYPASS:T-102:SM-0010:CUAD-03");
                if (fraude.isEmpty()) {
                    fraude = "T-102";
                }
            }
            case "reportes" -> {
                eventos.add("REPORTES_CSV@30");
                eventos.add("REPORTE@60:ACEITE_DIELECTRICO_DEGRADADO:T-101");
            }
            default -> throw new IllegalArgumentException("Escenario desconocido: " + escenario);
        }
    }

    private void validar() {
        if (k < 1 || intervaloSeg < 1 || tamanoLote < 1 || duracionSeg < 0 || velocidad < 0 || hilos < 1
                || hilosEnvio < 1) {
            throw new IllegalArgumentException("Parámetros fuera de rango (k>=1, intervalo>=1, lote>=1, velocidad>=0)");
        }
        if (tamanoLote > co.edu.smartgrid.comun.modelo.LoteDatagramas.TAMANO_MAXIMO) {
            throw new IllegalArgumentException("--lote=" + tamanoLote + " supera el máximo del contrato ("
                    + co.edu.smartgrid.comun.modelo.LoteDatagramas.TAMANO_MAXIMO + "): la ingesta lo rechazaría completo");
        }
        if (fraudeFraccion < 0 || fraudeFraccion >= 1) {
            throw new IllegalArgumentException("--fraude-fraccion debe estar en [0, 1)");
        }
        if (!List.of("consola", "archivo", "http", "ice").contains(transporte)) {
            throw new IllegalArgumentException("Transporte desconocido: " + transporte);
        }
    }

    public Path directorioOutbox() {
        return Path.of(outbox != null ? outbox : salida.resolve("outbox").toString());
    }

    public boolean outboxEnMemoria() {
        return "memoria".equals(outbox);
    }

    public Path archivoRegistro() {
        return registro != null ? registro : salida.resolve("registro-emitidos.csv");
    }
}
