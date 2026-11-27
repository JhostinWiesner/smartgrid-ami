package co.edu.smartgrid.distribuida.cod;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Gestiona las conexiones SSE de los navegadores conectados al COD, filtrando las notificaciones por los circuitos
 * asignados a cada usuario y despachando envíos de forma asíncrona para no bloquear el hilo de Ice.
 */
@Component
public class SseEmitterManager {

    private record Client(String usuario, boolean admin, Set<String> circuitos, SseEmitter emitter) { }

    private final CodNetworkState state;
    private final List<Client> clients = new CopyOnWriteArrayList<>();
    private final ExecutorService sseExecutor = new ThreadPoolExecutor(
            2, 8, 60L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1024),
            r -> {
                Thread t = new Thread(r, "cod-sse-dispatch");
                t.setDaemon(true);
                return t;
            },
            new ThreadPoolExecutor.DiscardOldestPolicy());

    public SseEmitterManager(CodNetworkState state) {
        this.state = state;
    }

    public SseEmitter register(String usuario, boolean admin, List<String> circuitoIds) {
        SseEmitter emitter = new SseEmitter(0L);
        Client client = new Client(usuario, admin, Set.copyOf(circuitoIds), emitter);
        clients.add(client);
        emitter.onCompletion(() -> clients.remove(client));
        emitter.onTimeout(() -> clients.remove(client));
        emitter.onError(e -> clients.remove(client));
        sendToClient(client);
        return emitter;
    }

    public void notifyCircuitChanged(String circuitId) {
        if (clients.isEmpty()) {
            return;
        }
        sseExecutor.submit(() -> {
            for (Client client : clients) {
                if (client.admin() || (circuitId != null && client.circuitos().contains(circuitId))) {
                    sendToClient(client);
                }
            }
        });
    }

    @Scheduled(fixedDelay = 15000)
    public void heartbeat() {
        for (Client client : clients) {
            try {
                client.emitter().send(SseEmitter.event().comment("ping"));
            } catch (IOException | IllegalStateException e) {
                clients.remove(client);
            }
        }
    }

    public int activeClients() {
        return clients.size();
    }

    private void sendToClient(Client client) {
        try {
            VistaEstado vista = client.admin()
                    ? state.red(client.usuario())
                    : state.circuitos(client.usuario(), List.copyOf(client.circuitos()));
            client.emitter().send(SseEmitter.event().name("estado").data(vista));
        } catch (IOException | IllegalStateException e) {
            clients.remove(client);
        }
    }
}
