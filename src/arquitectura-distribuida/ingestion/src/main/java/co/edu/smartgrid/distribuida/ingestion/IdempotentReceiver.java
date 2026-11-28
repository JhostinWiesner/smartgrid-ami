package co.edu.smartgrid.distribuida.ingestion;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * IdempotentReceiver: registro acotado y particionado (64 shards) en memoria para deduplicación O(1) sin contención
 * global entre hilos del pool de ZeroC Ice.
 */
public class IdempotentReceiver {

    private static final int SHARDS = 64;
    private static final int SHARD_MASK = SHARDS - 1;

    private final Map<UUID, Boolean>[] shards;
    private final Object[] locks;

    public IdempotentReceiver() {
        this(512_000);
    }

    @SuppressWarnings("unchecked")
    public IdempotentReceiver(int maxEntries) {
        if (maxEntries <= 0) {
            throw new IllegalArgumentException("maxEntries debe ser > 0");
        }
        int perShard = Math.max(1, (maxEntries + SHARDS - 1) / SHARDS);
        this.shards = new Map[SHARDS];
        this.locks = new Object[SHARDS];
        for (int i = 0; i < SHARDS; i++) {
            final int limit = perShard;
            this.locks[i] = new Object();
            this.shards[i] = new LinkedHashMap<>(Math.min(1024, limit), 0.75f, false) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<UUID, Boolean> eldest) {
                    return size() > limit;
                }
            };
        }
    }

    /** @return true si el id es nuevo y quedó registrado; false si ya había sido visto */
    public boolean markIfNew(UUID id) {
        if (id == null) {
            return false;
        }
        int idx = shardIndex(id);
        synchronized (locks[idx]) {
            Map<UUID, Boolean> map = shards[idx];
            if (map.containsKey(id)) {
                return false;
            }
            map.put(id, Boolean.TRUE);
            return true;
        }
    }

    /** Olvida un id que se registró pero no llegó a publicarse, para que el reintento del emisor se procese. */
    public void forget(UUID id) {
        if (id == null) {
            return;
        }
        int idx = shardIndex(id);
        synchronized (locks[idx]) {
            shards[idx].remove(id);
        }
    }

    public int size() {
        int total = 0;
        for (int i = 0; i < SHARDS; i++) {
            synchronized (locks[i]) {
                total += shards[i].size();
            }
        }
        return total;
    }

    private static int shardIndex(UUID id) {
        long mixed = id.getLeastSignificantBits() ^ id.getMostSignificantBits();
        return (int) (mixed ^ (mixed >>> 32)) & SHARD_MASK;
    }
}
