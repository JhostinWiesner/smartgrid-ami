package co.edu.smartgrid.cliente;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Resume el CSV de recepciones de E3: latencia emisión → recepción (p50, p95, p99, máximo) y aciertos por zona.
 *
 * <p>Aciertos: cada cambio de estado debe llegar a <b>todos</b> los operadores de su zona (circuito) y a ninguno de otras
 * zonas. Para cada cambio, los destinatarios esperados son los operadores asignados al circuito del elemento; el acierto de la
 * zona es recibidos / esperados (objetivo 100 %). Las recepciones de operadores de otra zona se cuentan aparte (objetivo 0). Si
 * se da el archivo de cambios esperados (de la base), también se cuentan los cambios que no llegaron a nadie.
 */
public final class Resumen {

    public record Resultado(long recepciones, long latenciaP50Ms, long latenciaP95Ms, long latenciaP99Ms, long latenciaMaxMs,
                            long cambiosDistintos, long esperadosEnZona, long recibidosEnZona, long recibidosEnOtrasZonas,
                            long cambiosNoRecibidos, Map<String, long[]> porZona) {
        /** Porcentaje de la zona notificada (recibidos / esperados), 100 si no hubo cambios. */
        public double porcentajeZonaNotificada() {
            return esperadosEnZona == 0 ? 100.0 : 100.0 * recibidosEnZona / esperadosEnZona;
        }
    }

    private Resumen() { }

    public static Resultado calcular(Path recepciones, Path esperados, MapaOperadores mapa) throws IOException {
        List<Long> latencias = new ArrayList<>();
        // por cambio (tipo|elemento|causa): operadores que lo recibieron
        Map<String, Set<String>> receptores = new HashMap<>();
        long recibidosEnOtrasZonas = 0;
        long recepcionesTotal = 0;
        List<String> lineas = Files.readAllLines(recepciones, StandardCharsets.UTF_8);
        for (String linea : lineas.subList(Math.min(1, lineas.size()), lineas.size())) {
            if (linea.isBlank()) {
                continue;
            }
            List<String> f = partir(linea);
            recepcionesTotal++;
            long latencia = Long.parseLong(f.get(9));
            if (latencia >= 0) {
                latencias.add(latencia);
            }
            boolean pertenece = Boolean.parseBoolean(f.get(10));
            if (!pertenece) {
                recibidosEnOtrasZonas++;
                continue;
            }
            receptores.computeIfAbsent(f.get(3) + "|" + f.get(4) + "|" + f.get(6), k -> new HashSet<>()).add(f.get(0));
        }

        // cambios a evaluar: los esperados (base de datos) o, si no hay, los observados
        Set<String> cambios = new HashSet<>(receptores.keySet());
        if (esperados != null) {
            List<String> filasEsperadas = Files.readAllLines(esperados, StandardCharsets.UTF_8);
            for (String l : filasEsperadas.subList(Math.min(1, filasEsperadas.size()), filasEsperadas.size())) {
                if (!l.isBlank()) {
                    List<String> f = partir(l);   // causa_id,tipo_elemento,elemento
                    cambios.add(f.get(1) + "|" + f.get(2) + "|" + f.get(0));
                }
            }
        }
        long esperadosEnZona = 0;
        long recibidosEnZona = 0;
        long noRecibidos = 0;
        Map<String, long[]> porZona = new TreeMap<>();   // zona → {esperados, recibidos}
        for (String c : cambios) {
            String[] p = c.split("\\|");
            String circuito = mapa.circuitoDe(p[0], p[1]);
            if (circuito == null) {
                continue;
            }
            int esperadosCambio = mapa.operadoresDe(circuito).size();
            int recibidos = receptores.getOrDefault(c, Set.of()).size();
            if (recibidos == 0) {
                noRecibidos++;
            }
            esperadosEnZona += esperadosCambio;
            recibidosEnZona += recibidos;
            long[] z = porZona.computeIfAbsent(mapa.zonaDeCircuito(circuito), k -> new long[2]);
            z[0] += esperadosCambio;
            z[1] += recibidos;
        }
        latencias.sort(Long::compare);
        return new Resultado(recepcionesTotal, percentil(latencias, 0.50), percentil(latencias, 0.95),
                percentil(latencias, 0.99), latencias.isEmpty() ? 0 : latencias.get(latencias.size() - 1), cambios.size(),
                esperadosEnZona, recibidosEnZona, recibidosEnOtrasZonas, noRecibidos, porZona);
    }

    /** Resumen legible y su versión clave,valor (para los scripts de métricas). */
    public static Map<String, String> aClaves(Resultado r) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("recepciones", Long.toString(r.recepciones()));
        m.put("cambios_distintos", Long.toString(r.cambiosDistintos()));
        m.put("latencia_p50_ms", Long.toString(r.latenciaP50Ms()));
        m.put("latencia_p95_ms", Long.toString(r.latenciaP95Ms()));
        m.put("latencia_p99_ms", Long.toString(r.latenciaP99Ms()));
        m.put("latencia_max_ms", Long.toString(r.latenciaMaxMs()));
        m.put("esperados_en_zona", Long.toString(r.esperadosEnZona()));
        m.put("recibidos_en_zona", Long.toString(r.recibidosEnZona()));
        m.put("porcentaje_zona_notificada", String.format(java.util.Locale.ROOT, "%.2f", r.porcentajeZonaNotificada()));
        m.put("recibidos_en_otras_zonas", Long.toString(r.recibidosEnOtrasZonas()));
        m.put("cambios_no_recibidos", Long.toString(r.cambiosNoRecibidos()));
        r.porZona().forEach((zona, v) -> m.put("zona[" + zona + "]",
                v[1] + "/" + v[0] + " (" + String.format(java.util.Locale.ROOT, "%.1f", v[0] == 0 ? 100.0 : 100.0 * v[1] / v[0]) + " %)"));
        return m;
    }

    public static void escribir(Resultado r, Path carpeta) throws IOException {
        Files.createDirectories(carpeta);
        StringBuilder texto = new StringBuilder();
        StringBuilder csv = new StringBuilder("clave,valor\n");
        aClaves(r).forEach((k, v) -> {
            texto.append(String.format("%-28s: %s%n", k, v));
            csv.append('"').append(k).append("\",").append(v).append('\n');
        });
        Files.writeString(carpeta.resolve("resumen-e3.txt"), texto.toString(), StandardCharsets.UTF_8);
        Files.writeString(carpeta.resolve("resumen-e3.csv"), csv.toString(), StandardCharsets.UTF_8);
    }

    private static long percentil(List<Long> ordenada, double p) {
        return ordenada.isEmpty() ? 0 : ordenada.get((int) Math.min(ordenada.size() - 1, Math.floor(p * ordenada.size())));
    }

    /** Parte una línea CSV respetando comillas. */
    static List<String> partir(String linea) {
        List<String> campos = new ArrayList<>();
        StringBuilder actual = new StringBuilder();
        boolean entre = false;
        for (int i = 0; i < linea.length(); i++) {
            char c = linea.charAt(i);
            if (entre) {
                if (c == '"' && i + 1 < linea.length() && linea.charAt(i + 1) == '"') {
                    actual.append('"');
                    i++;
                } else if (c == '"') {
                    entre = false;
                } else {
                    actual.append(c);
                }
            } else if (c == '"') {
                entre = true;
            } else if (c == ',') {
                campos.add(actual.toString());
                actual.setLength(0);
            } else {
                actual.append(c);
            }
        }
        campos.add(actual.toString());
        return campos;
    }
}
