package co.edu.smartgrid.distribuida.processing;

import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.distribuida.ice.IceHelper;
import com.zeroc.Ice.Communicator;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import smartgrid.persistence.ElementStateRecord;
import smartgrid.persistence.EventRecord;
import smartgrid.persistence.PersistenceServicePrx;
import smartgrid.persistence.ReadingRecord;
import smartgrid.persistence.StateChangeRecord;

import java.time.Instant;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Implementación remota de {@link PersistenceAPI} vía ZeroC Ice hacia {@code OperativeStorage}
 * ({@code smartgrid.processing.persistence-mode=ice}).
 */
@Component
@ConditionalOnProperty(name = "smartgrid.processing.persistence-mode", havingValue = "ice")
public class IcePersistenceAPI implements PersistenceAPI {

    private final String proxyString;
    private Communicator communicator;
    private PersistenceServicePrx proxy;

    public IcePersistenceAPI(
            @Value("${smartgrid.processing.operative-storage-proxy:PersistenceService:tcp -h localhost -p 10003}")
            String proxyString) {
        this.proxyString = proxyString;
    }

    @PostConstruct
    public void init() {
        communicator = IceHelper.initialize(Map.of());
        proxy = PersistenceServicePrx.checkedCast(communicator.stringToProxy(proxyString));
    }

    @PreDestroy
    public void destroy() {
        if (communicator != null) {
            communicator.destroy();
        }
    }

    @Override
    public Set<UUID> insertNewReadings(UUID loteId, Instant recibidoEn, List<Datagrama> datagramas) {
        if (datagramas.isEmpty()) {
            return Set.of();
        }
        ReadingRecord[] records = datagramas.stream()
                .map(d -> new ReadingRecord(
                        d.id().toString(),
                        d.medidorId(),
                        d.transformadorId(),
                        d.timestamp().toString(),
                        d.voltajeRms().doubleValue(),
                        d.potenciaActivaKw().doubleValue(),
                        d.energiaAcumuladaKwh().doubleValue(),
                        d.codigoEvento(),
                        d.emitidoEn().toString()))
                .toArray(ReadingRecord[]::new);
        String[] inserted = proxy.insertNewReadings(loteId.toString(), recibidoEn.toString(), records);
        Set<UUID> out = new HashSet<>(inserted.length);
        for (String id : inserted) {
            out.add(UUID.fromString(id));
        }
        return out;
    }

    @Override
    public void insertEvents(List<FilaEvento> eventos) {
        if (eventos.isEmpty()) {
            return;
        }
        proxy.insertEvents(eventos.stream().map(IcePersistenceAPI::toEventRecord).toArray(EventRecord[]::new));
    }

    @Override
    public boolean insertEventIfNew(FilaEvento evento) {
        return proxy.insertEventIfNew(toEventRecord(evento));
    }

    @Override
    public void saveStates(List<FilaEstado> estados) {
        if (estados.isEmpty()) {
            return;
        }
        proxy.saveStates(estados.stream()
                .map(s -> new ElementStateRecord(s.tipo(), s.id(), s.estado(), s.persistente(), s.desde().toString()))
                .toArray(ElementStateRecord[]::new));
    }

    @Override
    public void recordStateChanges(List<FilaCambio> cambios) {
        if (cambios.isEmpty()) {
            return;
        }
        proxy.recordStateChanges(cambios.stream()
                .map(c -> new StateChangeRecord(c.tipo(), c.id(), c.anterior(), c.nuevo(),
                        c.causaId().toString(), c.ocurridoEn().toString()))
                .toArray(StateChangeRecord[]::new));
    }

    @Override
    public List<FilaEstado> loadAllStates() {
        return Arrays.stream(proxy.loadAllStates())
                .map(s -> new FilaEstado(s.elementType, s.elementId, s.state, s.persistentState,
                        Instant.parse(s.since)))
                .toList();
    }

    private static EventRecord toEventRecord(FilaEvento e) {
        return new EventRecord(
                e.eventoId().toString(),
                e.origen(),
                nonNull(e.dispositivoId()),
                e.transformadorId(),
                e.codigo(),
                e.desconocido(),
                nonNull(e.categoria()),
                nonNull(e.prioridad()),
                e.estadoResultante(),
                nonNull(e.cuadrillaId()),
                nonNull(e.referenciaExterna()),
                e.ocurridoEn().toString()
        );
    }

    private static String nonNull(String s) {
        return s == null ? "" : s;
    }
}
