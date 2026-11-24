package co.edu.smartgrid.simulador.registro;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * Registro de emitidos en CSV para conciliar pérdidas y latencias:
 * {@code id,dispositivo,codigo,emitidoEn,confirmadoEn,intentos,resultado}.
 * Cada fila se escribe cuando el elemento queda resuelto; al cerrar, los que siguen sin confirmar se escriben con
 * {@code confirmadoEn} vacío y resultado {@code SIN_CONFIRMAR}. Cubre datagramas y reportes de campo.
 */
public final class RegistroEmitidos implements AutoCloseable {

    private static final class Entrada {
        final String dispositivo;
        final String codigo;
        final Instant emitidoEn;
        volatile int intentos;

        Entrada(String dispositivo, String codigo, Instant emitidoEn) {
            this.dispositivo = dispositivo;
            this.codigo = codigo;
            this.emitidoEn = emitidoEn;
        }
    }

    /** Totales de una ejecución. */
    public record Resumen(long emitidos, long aceptados, long duplicados, long rechazados, long sinConfirmar,
                          long latenciaP50Ms, long latenciaP95Ms, long latenciaMaxMs) { }

    private final BufferedWriter escritor;
    private final Map<UUID, Entrada> pendientes = new ConcurrentHashMap<>();
    private final LongAdder emitidos = new LongAdder();
    private final LongAdder aceptados = new LongAdder();
    private final LongAdder duplicados = new LongAdder();
    private final LongAdder rechazados = new LongAdder();
    private final List<Long> latenciasMs = new ArrayList<>();
    private boolean cerrado;

    /** @param anexar true para continuar un registro previo (reinicio con lotes pendientes en el outbox) */
    public RegistroEmitidos(Path archivo, boolean anexar) {
        try {
            if (archivo.getParent() != null) {
                Files.createDirectories(archivo.getParent());
            }
            boolean existe = anexar && Files.exists(archivo) && Files.size(archivo) > 0;
            this.escritor = existe
                    ? Files.newBufferedWriter(archivo, StandardCharsets.UTF_8, StandardOpenOption.APPEND)
                    : Files.newBufferedWriter(archivo, StandardCharsets.UTF_8);
            if (!existe) {
                escritor.write("id,dispositivo,codigo,emitidoEn,confirmadoEn,intentos,resultado");
                escritor.newLine();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public void emitido(UUID id, String dispositivo, String codigo, Instant emitidoEn) {
        if (pendientes.put(id, new Entrada(dispositivo, codigo, emitidoEn)) == null) {
            emitidos.increment();
        }
    }

    public void actualizarIntentos(Collection<UUID> ids, int intentos) {
        for (UUID id : ids) {
            Entrada e = pendientes.get(id);
            if (e != null) {
                e.intentos = intentos;
            }
        }
    }

    /** @param resultado ACEPTADO, DUPLICADO o RECHAZADO */
    public void confirmado(UUID id, Instant confirmadoEn, int intentos, String resultado) {
        Entrada e = pendientes.remove(id);
        if (e == null) {
            return;
        }
        switch (resultado) {
            case "ACEPTADO" -> aceptados.increment();
            case "DUPLICADO" -> duplicados.increment();
            default -> rechazados.increment();
        }
        long ms = java.time.Duration.between(e.emitidoEn, confirmadoEn).toMillis();
        synchronized (this) {
            latenciasMs.add(ms);
            escribir(id, e, confirmadoEn.toString(), intentos, resultado);
        }
    }

    public int pendientes() {
        return pendientes.size();
    }

    public Resumen resumen() {
        List<Long> l;
        synchronized (this) {
            l = new ArrayList<>(latenciasMs);
        }
        l.sort(Long::compare);
        return new Resumen(emitidos.sum(), aceptados.sum(), duplicados.sum(), rechazados.sum(), pendientes.size(),
                percentil(l, 0.50), percentil(l, 0.95), l.isEmpty() ? 0 : l.get(l.size() - 1));
    }

    private static long percentil(List<Long> ordenada, double p) {
        return ordenada.isEmpty() ? 0 : ordenada.get((int) Math.min(ordenada.size() - 1, Math.floor(p * ordenada.size())));
    }

    @Override
    public synchronized void close() {
        if (cerrado) {
            return;
        }
        cerrado = true;
        pendientes.forEach((id, e) -> escribir(id, e, "", e.intentos, "SIN_CONFIRMAR"));
        try {
            escritor.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void escribir(UUID id, Entrada e, String confirmadoEn, int intentos, String resultado) {
        try {
            escritor.write(id + "," + e.dispositivo + "," + e.codigo + "," + e.emitidoEn + "," + confirmadoEn + ","
                    + intentos + "," + resultado);
            escritor.newLine();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
