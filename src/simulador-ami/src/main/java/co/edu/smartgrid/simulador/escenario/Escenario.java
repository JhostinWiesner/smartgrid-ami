package co.edu.smartgrid.simulador.escenario;

import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.comun.modelo.Circuito;
import co.edu.smartgrid.comun.modelo.Transformador;
import co.edu.smartgrid.comun.topologia.DispositivoSintetico;
import co.edu.smartgrid.comun.topologia.Topologia;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Eventos programados (en segundos simulados desde el inicio), deterministas: no hay estado mutable.
 *
 * <p>Sintaxis de {@code --evento}: {@code TIPO@seg[:arg...][+dur]}
 * <ul>
 *   <li>{@code LAST_GASP@60:MT-01+120}: LAST_GASP de todos los dispositivos del objetivo (circuito, transformador
 *       o dispositivo) y silencio durante {@code dur} s (60 por defecto).</li>
 *   <li>{@code OVERLOAD@30:T-101}, {@code VOLTAGE_SAG@30:SM-0001}, {@code TAMPER_ALARM@30:SM-0010}: puntuales
 *       (una lectura; con {@code +dur} duran {@code dur} s).</li>
 *   <li>{@code REPORTE@30:CODIGO:T-101[:SM-0002][:CUAD-03]}: un reporte de campo con un código del catálogo, del
 *       medidor y/o de la cuadrilla indicados (si no se da cuadrilla, se elige una con la semilla).</li>
 *   <li>{@code REPORTES_CSV@30}: reproduce eventos_cuadrillas.csv.</li>
 *   <li>{@code CORTE_TERMINAL@60:CUAD-03+120}: deja sin conexión al terminal de campo (FieldTerminal) de esa
 *       cuadrilla durante 120 s; sus reportes quedan en su outbox y se entregan al volver la red.</li>
 * </ul>
 * {@code --corte-red=T-101,MT-02@60+120}: deja sin conexión a los macromedidores (y por tanto a todo su
 * transformador) indicados (macromedidor, transformador o circuito) entre {@code 60} y {@code 180} s.
 */
public final class Escenario {

    public enum Tipo { LAST_GASP, OVERLOAD, VOLTAGE_SAG, TAMPER_ALARM, REPORTE, REPORTES_CSV, CORTE_TERMINAL }

    /** Cuadrillas (terminales de campo) por defecto: CUAD-01 a CUAD-05. */
    public static final List<String> CUADRILLAS_POR_DEFECTO =
            List.of("CUAD-01", "CUAD-02", "CUAD-03", "CUAD-04", "CUAD-05");

    /**
     * {@code objetivo}: dispositivo, transformador o circuito (eventos de medidores) o cuadrilla (CORTE_TERMINAL).
     * {@code cuadrillaId} solo en REPORTE (nulo = elegir con la semilla).
     */
    public record Evento(Tipo tipo, long inicioSeg, String objetivo, long duracionSeg, String codigoCampo,
                         String transformadorId, String medidorId, String cuadrillaId) { }

    public record CorteRed(Set<String> macromedidores, long inicioSeg, long duracionSeg) { }

    private static final long DURACION_LAST_GASP_SEG = 60;

    private final List<Evento> eventos;
    private final List<CorteRed> cortes;

    private Escenario(List<Evento> eventos, List<CorteRed> cortes) {
        this.eventos = List.copyOf(eventos);
        this.cortes = List.copyOf(cortes);
    }

    public static Escenario vacio() {
        return new Escenario(List.of(), List.of());
    }

    public static Escenario construir(Topologia topologia, CatalogoEventosCampo catalogo, List<String> especEventos,
                                      List<String> especCortes) {
        return construir(topologia, catalogo, CUADRILLAS_POR_DEFECTO, especEventos, especCortes);
    }

    /** @param cuadrillas terminales de campo configurados (ids válidos de cuadrilla) */
    public static Escenario construir(Topologia topologia, CatalogoEventosCampo catalogo, List<String> cuadrillas,
                                      List<String> especEventos, List<String> especCortes) {
        List<Evento> eventos = new ArrayList<>();
        for (String s : especEventos) {
            eventos.add(parsearEvento(s, topologia, catalogo, cuadrillas));
        }
        List<CorteRed> cortes = new ArrayList<>();
        for (String s : especCortes) {
            cortes.add(parsearCorte(s, topologia));
        }
        return new Escenario(eventos, cortes);
    }

    public List<Evento> eventos() {
        return eventos;
    }

    public List<CorteRed> cortes() {
        return cortes;
    }

    /** Condición de un dispositivo en el instante {@code offsetSeg} (múltiplo del intervalo). */
    public Condicion condicion(String dispositivoId, String transformadorId, String circuitoId, long offsetSeg,
                               int intervaloSeg) {
        Condicion resultado = Condicion.NORMAL;
        for (Evento e : eventos) {
            if (e.tipo() == Tipo.REPORTE || e.tipo() == Tipo.REPORTES_CSV || e.tipo() == Tipo.CORTE_TERMINAL
                    || !afecta(e.objetivo(), dispositivoId, transformadorId, circuitoId)) {
                continue;
            }
            long ini = disparo(e.inicioSeg(), intervaloSeg);
            if (e.tipo() == Tipo.LAST_GASP) {
                long dur = e.duracionSeg() > 0 ? e.duracionSeg() : DURACION_LAST_GASP_SEG;
                if (offsetSeg > ini && offsetSeg < ini + dur) {
                    return Condicion.SILENCIO;
                }
                if (offsetSeg == ini) {
                    resultado = new Condicion("LAST_GASP", 1.0, 1.0, false);
                }
            } else if (offsetSeg >= ini && offsetSeg < ini + Math.max(e.duracionSeg(), intervaloSeg)
                    && resultado.esNormal()) {
                resultado = switch (e.tipo()) {
                    case OVERLOAD -> new Condicion("OVERLOAD", 1.5, 1.0, false);
                    case VOLTAGE_SAG -> new Condicion("VOLTAGE_SAG", 1.0, 0.85, false);
                    default -> new Condicion("TAMPER_ALARM", 1.0, 1.0, false);
                };
            }
        }
        return resultado;
    }

    /** Eventos de reporte de campo que se disparan en este instante. */
    public List<Evento> reportesEn(long offsetSeg, int intervaloSeg) {
        List<Evento> out = new ArrayList<>();
        for (Evento e : eventos) {
            if ((e.tipo() == Tipo.REPORTE || e.tipo() == Tipo.REPORTES_CSV)
                    && disparo(e.inicioSeg(), intervaloSeg) == offsetSeg) {
                out.add(e);
            }
        }
        return out;
    }

    /** ¿El macromedidor está sin conexión en ese instante? */
    public boolean sinRed(String macromedidorId, long offsetSeg) {
        for (CorteRed c : cortes) {
            if (c.macromedidores().contains(macromedidorId)
                    && offsetSeg >= c.inicioSeg() && offsetSeg < c.inicioSeg() + c.duracionSeg()) {
                return true;
            }
        }
        return false;
    }

    /** ¿El terminal de campo de esa cuadrilla está sin conexión en ese instante? */
    public boolean sinRedTerminal(String cuadrillaId, long offsetSeg) {
        for (Evento e : eventos) {
            if (e.tipo() == Tipo.CORTE_TERMINAL && e.objetivo().equals(cuadrillaId)
                    && offsetSeg >= e.inicioSeg() && offsetSeg < e.inicioSeg() + e.duracionSeg()) {
                return true;
            }
        }
        return false;
    }

    /** Primer instante de lectura (múltiplo del intervalo) a partir del cual se aplica un evento. */
    static long disparo(long inicioSeg, int intervaloSeg) {
        return ((inicioSeg + intervaloSeg - 1) / intervaloSeg) * intervaloSeg;
    }

    private static boolean afecta(String objetivo, String dispositivoId, String transformadorId, String circuitoId) {
        return objetivo.equals(dispositivoId) || objetivo.equals(transformadorId) || objetivo.equals(circuitoId);
    }

    // ---- análisis de especificaciones -------------------------------------------------------------

    private static Evento parsearEvento(String spec, Topologia topo, CatalogoEventosCampo catalogo,
                                        List<String> cuadrillas) {
        try {
            String s = spec.trim();
            long dur = 0;
            int mas = s.lastIndexOf('+');
            if (mas >= 0) {
                dur = Long.parseLong(s.substring(mas + 1));
                s = s.substring(0, mas);
            }
            int arroba = s.indexOf('@');
            Tipo tipo = Tipo.valueOf(s.substring(0, arroba).trim().toUpperCase());
            String[] partes = s.substring(arroba + 1).split(":");
            long inicio = Long.parseLong(partes[0].trim());
            switch (tipo) {
                case LAST_GASP, OVERLOAD, VOLTAGE_SAG, TAMPER_ALARM -> {
                    String objetivo = partes[1].trim();
                    validarObjetivo(objetivo, topo);
                    return new Evento(tipo, inicio, objetivo, dur, null, null, null, null);
                }
                case REPORTE -> {
                    String codigo = partes[1].trim();
                    String trafo = partes[2].trim();
                    String medidor = null;
                    String cuadrilla = null;
                    for (int i = 3; i < partes.length; i++) {   // opcionales, en cualquier orden
                        String p = partes[i].trim();
                        if (p.startsWith("CUAD-")) {
                            cuadrilla = p;
                        } else {
                            medidor = p;
                        }
                    }
                    if (cuadrilla != null && !cuadrillas.contains(cuadrilla)) {
                        throw new IllegalArgumentException("cuadrilla no configurada: " + cuadrilla);
                    }
                    if (catalogo.buscar(codigo).isEmpty()) {
                        throw new IllegalArgumentException("código fuera del catálogo: " + codigo);
                    }
                    if (!topo.existeTransformador(trafo)) {
                        throw new IllegalArgumentException("transformador inexistente: " + trafo);
                    }
                    if (medidor != null && !topo.admiteDispositivo(medidor, trafo)) {
                        throw new IllegalArgumentException("dispositivo inexistente en " + trafo + ": " + medidor);
                    }
                    return new Evento(tipo, inicio, null, 0, codigo, trafo, medidor, cuadrilla);
                }
                case CORTE_TERMINAL -> {
                    String cuadrilla = partes[1].trim();
                    if (!cuadrillas.contains(cuadrilla)) {
                        throw new IllegalArgumentException("cuadrilla no configurada: " + cuadrilla);
                    }
                    if (dur <= 0) {
                        throw new IllegalArgumentException("requiere una duración (+dur)");
                    }
                    return new Evento(tipo, inicio, cuadrilla, dur, null, null, null, null);
                }
                default -> {
                    return new Evento(tipo, inicio, null, 0, null, null, null, null);
                }
            }
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Evento inválido '" + spec + "': " + e.getMessage(), e);
        }
    }

    private static CorteRed parsearCorte(String spec, Topologia topo) {
        try {
            String s = spec.trim();
            int mas = s.lastIndexOf('+');
            long dur = Long.parseLong(s.substring(mas + 1));
            s = s.substring(0, mas);
            int arroba = s.indexOf('@');
            long inicio = Long.parseLong(s.substring(arroba + 1).trim());
            Set<String> macros = new LinkedHashSet<>();
            for (String objetivo : s.substring(0, arroba).split(",")) {
                macros.addAll(macrosDe(objetivo.trim(), topo));
            }
            return new CorteRed(macros, inicio, dur);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Corte de red inválido '" + spec
                    + "' (use obj1,obj2@inicio+duracion): " + e.getMessage(), e);
        }
    }

    private static Set<String> macrosDe(String objetivo, Topologia topo) {
        Set<String> macros = new LinkedHashSet<>();
        for (Transformador t : topo.transformadores()) {
            if (objetivo.equals(t.id()) || objetivo.equals(t.macromedidorId()) || objetivo.equals(t.circuitoId())) {
                macros.add(t.macromedidorId());
            }
        }
        if (macros.isEmpty()) {
            throw new IllegalArgumentException("objetivo desconocido: " + objetivo);
        }
        return macros;
    }

    private static void validarObjetivo(String objetivo, Topologia topo) {
        boolean ok = topo.existeDispositivo(objetivo) || topo.existeTransformador(objetivo)
                || topo.circuitos().stream().map(Circuito::id).anyMatch(objetivo::equals)
                || DispositivoSintetico.esSintetico(objetivo);
        if (!ok) {
            throw new IllegalArgumentException("objetivo desconocido: " + objetivo);
        }
    }
}
