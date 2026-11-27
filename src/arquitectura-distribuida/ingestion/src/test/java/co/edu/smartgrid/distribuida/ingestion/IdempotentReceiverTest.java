package co.edu.smartgrid.distribuida.ingestion;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class IdempotentReceiverTest {

    @Test
    void marcaNuevosYDetectaDuplicadosConLimiteAcotado() {
        IdempotentReceiver receiver = new IdempotentReceiver(128);
        UUID a = UUID.randomUUID();
        assertThat(receiver.markIfNew(a)).isTrue();
        assertThat(receiver.markIfNew(a)).isFalse();

        for (int i = 0; i < 500; i++) {
            receiver.markIfNew(UUID.randomUUID());
        }
        assertThat(receiver.size()).isLessThanOrEqualTo(128);
    }

    @Test
    void soportaAltaConcurrenciaSinCondicionesDeCarrera() throws Exception {
        IdempotentReceiver receiver = new IdempotentReceiver(200_000);
        int threads = 16;
        int uniqueIds = 10_000;
        List<UUID> sharedIds = new ArrayList<>(uniqueIds);
        for (int i = 0; i < uniqueIds; i++) {
            sharedIds.add(UUID.randomUUID());
        }

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        AtomicInteger acceptedCount = new AtomicInteger();
        Set<UUID> acceptedSet = ConcurrentHashMap.newKeySet();

        List<Future<?>> futures = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            futures.add(pool.submit(() -> {
                for (UUID id : sharedIds) {
                    if (receiver.markIfNew(id)) {
                        acceptedCount.incrementAndGet();
                        acceptedSet.add(id);
                    }
                }
            }));
        }
        for (Future<?> f : futures) {
            f.get();
        }
        pool.shutdown();

        assertThat(acceptedCount.get()).isEqualTo(uniqueIds);
        assertThat(acceptedSet).hasSize(uniqueIds);
        assertThat(receiver.size()).isEqualTo(uniqueIds);
    }
}
