package co.edu.smartgrid.simulador.borde;

import co.edu.smartgrid.comun.modelo.LoteDatagramas;
import co.edu.smartgrid.comun.modelo.ReporteCampo;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Fábrica de los outbox de cada dispositivo emisor. En disco:
 * <pre>
 *   base/macro/MACRO-T-xxx/    un outbox de lotes por Macrometer
 *   base/terminal/CUAD-0x/     un outbox de reportes por terminal de campo
 * </pre>
 * Con {@code base} nulo los outbox son en memoria. Cada dispositivo obtiene siempre la misma instancia.
 */
public final class AlmacenOutbox {

    private final Path base;
    private final Map<String, Outbox<LoteDatagramas>> macros = new ConcurrentHashMap<>();
    private final Map<String, Outbox<ReporteCampo>> terminales = new ConcurrentHashMap<>();

    /** @param base directorio raíz del outbox; nulo para memoria */
    public AlmacenOutbox(Path base) {
        this.base = base;
    }

    public static AlmacenOutbox enMemoria() {
        return new AlmacenOutbox(null);
    }

    /** Outbox del Macrometer (y su TelemetrySender). */
    public Outbox<LoteDatagramas> macro(String macromedidorId) {
        return macros.computeIfAbsent(macromedidorId, id -> base == null
                ? new OutboxMemoria<>(TipoMensaje.LOTE)
                : new OutboxArchivo<>(base.resolve("macro").resolve(id), TipoMensaje.LOTE));
    }

    /** Outbox de un terminal de campo (el de una cuadrilla); lo usa MaintenanceApp. */
    public Outbox<ReporteCampo> terminal(String cuadrillaId) {
        return terminales.computeIfAbsent(cuadrillaId, id -> base == null
                ? new OutboxMemoria<>(TipoMensaje.REPORTE)
                : new OutboxArchivo<>(base.resolve("terminal").resolve(id), TipoMensaje.REPORTE));
    }

    /** Terminales con carpeta en disco (para retomar sus pendientes al reiniciar). */
    public Set<String> terminalesEnDisco() {
        Set<String> out = new TreeSet<>(terminales.keySet());
        if (base != null && Files.isDirectory(base.resolve("terminal"))) {
            try (Stream<Path> s = Files.list(base.resolve("terminal"))) {
                s.filter(Files::isDirectory).forEach(p -> out.add(p.getFileName().toString()));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return out;
    }

    /** ¿Hay mensajes pendientes guardados en disco (de una ejecución anterior)? */
    public boolean hayPendientesEnDisco() {
        if (base == null || !Files.isDirectory(base)) {
            return false;
        }
        try (Stream<Path> s = Files.walk(base)) {
            return s.anyMatch(p -> p.getFileName().toString().endsWith(".json"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
