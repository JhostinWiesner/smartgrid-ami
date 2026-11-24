package co.edu.smartgrid.simulador.generacion;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/**
 * Identificador de corrida: parte de los ids de datagramas, lotes y reportes. Se guarda en
 * {@code <salida>/corrida.txt}: un reinicio sobre la misma salida la reutiliza (mismos ids, el outbox sigue
 * funcionando); con una salida nueva o con otro {@code --corrida} los ids cambian.
 */
public final class Corrida {

    public static final String ARCHIVO = "corrida.txt";

    private Corrida() { }

    /**
     * @param explicita valor de {@code --corrida} (nulo si no se dio). Si se da, se usa y se guarda; si no, se
     *                  reutiliza la guardada en {@code salida} o se genera una nueva (y se guarda).
     */
    public static String resolver(Path salida, String explicita) {
        Path archivo = salida.resolve(ARCHIVO);
        try {
            if (explicita != null && !explicita.isBlank()) {
                guardar(archivo, explicita.trim());
                return explicita.trim();
            }
            if (Files.exists(archivo)) {
                String guardada = Files.readString(archivo, StandardCharsets.UTF_8).trim();
                if (!guardada.isEmpty()) {
                    return guardada;
                }
            }
            String nueva = UUID.randomUUID().toString().substring(0, 8);
            guardar(archivo, nueva);
            return nueva;
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo leer o guardar la corrida en " + archivo, e);
        }
    }

    private static void guardar(Path archivo, String corrida) throws IOException {
        Files.createDirectories(archivo.getParent());
        Files.writeString(archivo, corrida + System.lineSeparator(), StandardCharsets.UTF_8);
    }
}
