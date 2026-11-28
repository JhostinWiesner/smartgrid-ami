package co.edu.smartgrid.cliente;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

/**
 * CSV de recepciones: una fila por cambio de estado recibido por un operador.
 * {@code operador,zona,circuito_operador,tipo_elemento,elemento,estado,causa_id,emitido_en,recibido_en,latencia_ms,
 * pertenece_a_zona}.
 */
public final class RegistroRecepciones implements AutoCloseable {

    public static final String ENCABEZADO = "operador,zona,circuito_operador,tipo_elemento,elemento,estado,causa_id,"
            + "emitido_en,recibido_en,latencia_ms,pertenece_a_zona";

    private final BufferedWriter escritor;

    public RegistroRecepciones(Path archivo) {
        try {
            if (archivo.getParent() != null) {
                Files.createDirectories(archivo.getParent());
            }
            escritor = Files.newBufferedWriter(archivo, StandardCharsets.UTF_8);
            escritor.write(ENCABEZADO);
            escritor.newLine();
            escritor.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public synchronized void registrar(MapaOperadores.Operador operador, DetectorCambios.Cambio cambio, Instant recibidoEn,
                                       boolean perteneceAZona) {
        long latencia = cambio.emitidoEn() == null ? -1
                : java.time.Duration.between(cambio.emitidoEn(), recibidoEn).toMillis();
        try {
            escritor.write(String.join(",", operador.operadorId(), campo(operador.zona()), operador.circuitoId(),
                    cambio.tipoElemento(), cambio.elemento(), cambio.estado(), cambio.causaId(),
                    cambio.emitidoEn() == null ? "" : cambio.emitidoEn().toString(), recibidoEn.toString(),
                    Long.toString(latencia), Boolean.toString(perteneceAZona)));
            escritor.newLine();
            escritor.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String campo(String s) {
        if (s == null) {
            return "";
        }
        return s.contains(",") || s.contains("\"") ? "\"" + s.replace("\"", "\"\"") + "\"" : s;
    }

    @Override
    public synchronized void close() {
        try {
            escritor.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
