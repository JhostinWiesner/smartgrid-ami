package co.edu.smartgrid.simulador.borde;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Outbox en memoria (pruebas y cargas altas): no sobrevive a un reinicio. */
public final class OutboxMemoria<T> implements Outbox<T> {

    private final TipoMensaje<T> tipo;
    private final Map<UUID, T> mensajes = new ConcurrentHashMap<>();

    public OutboxMemoria(TipoMensaje<T> tipo) {
        this.tipo = tipo;
    }

    @Override
    public void persistBatch(T mensaje) {
        mensajes.put(tipo.id().apply(mensaje), mensaje);
    }

    @Override
    public List<T> fetchPending() {
        List<T> out = new ArrayList<>(mensajes.values());
        out.sort(Comparator.comparing(tipo.emitidoEn()));
        return out;
    }

    @Override
    public void markAck(UUID id) {
        mensajes.remove(id);
    }

    @Override
    public int pendientes() {
        return mensajes.size();
    }
}
