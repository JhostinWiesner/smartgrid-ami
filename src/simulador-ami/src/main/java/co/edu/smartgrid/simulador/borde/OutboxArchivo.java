package co.edu.smartgrid.simulador.borde;

import co.edu.smartgrid.simulador.transporte.Json;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/** Outbox en un directorio propio del dispositivo: un archivo {@code <id>.json} por mensaje (escritura atómica). */
public final class OutboxArchivo<T> implements Outbox<T> {

    private final Path directorio;
    private final TipoMensaje<T> tipo;
    private final Set<UUID> pendientes = ConcurrentHashMap.newKeySet();

    public OutboxArchivo(Path directorio, TipoMensaje<T> tipo) {
        this.directorio = directorio;
        this.tipo = tipo;
        try {
            Files.createDirectories(directorio);
            try (Stream<Path> s = Files.list(directorio)) {
                s.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".json")).forEach(n ->
                        pendientes.add(UUID.fromString(n.substring(0, n.length() - 5))));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void persistBatch(T mensaje) {
        UUID id = tipo.id().apply(mensaje);
        Path destino = archivo(id);
        Path tmp = directorio.resolve(id + ".json.tmp");
        try {
            Files.write(tmp, Json.mapper().writeValueAsBytes(mensaje));
            try {
                Files.move(tmp, destino, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, destino, StandardCopyOption.REPLACE_EXISTING);
            }
            pendientes.add(id);
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo persistir " + destino, e);
        }
    }

    @Override
    public List<T> fetchPending() {
        List<T> out = new ArrayList<>();
        for (UUID id : List.copyOf(pendientes)) {
            try {
                out.add(Json.mapper().readValue(archivo(id).toFile(), tipo.clase()));
            } catch (IOException e) {
                throw new UncheckedIOException("No se pudo leer " + archivo(id), e);
            }
        }
        out.sort(Comparator.comparing(tipo.emitidoEn()));
        return out;
    }

    @Override
    public void markAck(UUID id) {
        try {
            Files.deleteIfExists(archivo(id));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        pendientes.remove(id);
    }

    @Override
    public int pendientes() {
        return pendientes.size();
    }

    private Path archivo(UUID id) {
        return directorio.resolve(id + ".json");
    }
}
