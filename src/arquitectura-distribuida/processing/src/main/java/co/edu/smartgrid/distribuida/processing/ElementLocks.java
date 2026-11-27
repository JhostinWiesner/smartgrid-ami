package co.edu.smartgrid.distribuida.processing;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/** Locks por transformador y por circuito para preservar el orden de cálculo de transiciones en memoria. */
@Component
public class ElementLocks {

    private final Map<String, ReentrantLock> transformadores = new ConcurrentHashMap<>();
    private final Map<String, ReentrantLock> circuitos = new ConcurrentHashMap<>();

    public ReentrantLock transformador(String id) {
        return transformadores.computeIfAbsent(id, k -> new ReentrantLock());
    }

    public ReentrantLock circuito(String id) {
        return circuitos.computeIfAbsent(id, k -> new ReentrantLock());
    }
}
