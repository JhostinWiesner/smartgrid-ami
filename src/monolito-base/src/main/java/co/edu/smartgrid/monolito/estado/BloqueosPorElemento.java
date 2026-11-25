package co.edu.smartgrid.monolito.estado;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Locks en memoria (un solo proceso) por transformador y por circuito. Los lotes de un mismo transformador se
 * procesan uno a la vez; el lock del circuito solo se toma cuando cambia el estado de un transformador y se mantiene
 * hasta terminar la transacción (para que el siguiente lote lea la caché ya actualizada). Orden de adquisición siempre
 * transformadores (en orden alfabético) y después circuito: no hay interbloqueos.
 */
@Component
public class BloqueosPorElemento {

    private final Map<String, ReentrantLock> transformadores = new ConcurrentHashMap<>();
    private final Map<String, ReentrantLock> circuitos = new ConcurrentHashMap<>();

    public ReentrantLock transformador(String id) {
        return transformadores.computeIfAbsent(id, k -> new ReentrantLock());
    }

    public ReentrantLock circuito(String id) {
        return circuitos.computeIfAbsent(id, k -> new ReentrantLock());
    }
}
