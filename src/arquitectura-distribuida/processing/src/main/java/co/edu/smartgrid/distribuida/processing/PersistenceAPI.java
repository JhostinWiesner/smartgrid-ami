package co.edu.smartgrid.distribuida.processing;

import co.edu.smartgrid.comun.modelo.Datagrama;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Contrato de persistencia operativa (PersistenceAPI). Permite alternar entre acceso JDBC directo y proxy Ice
 * hacia el nodo OperativeStorage.
 */
public interface PersistenceAPI {

    record FilaEvento(UUID eventoId, String origen, String dispositivoId, String transformadorId, String codigo,
                      boolean desconocido, String categoria, String prioridad, String estadoResultante,
                      String cuadrillaId, String referenciaExterna, Instant ocurridoEn) { }

    record FilaEstado(String tipo, String id, String estado, String persistente, Instant desde) { }

    record FilaCambio(String tipo, String id, String anterior, String nuevo, UUID causaId, Instant ocurridoEn) { }

    Set<UUID> insertNewReadings(UUID loteId, Instant recibidoEn, List<Datagrama> datagramas);

    void insertEvents(List<FilaEvento> eventos);

    boolean insertEventIfNew(FilaEvento evento);

    void saveStates(List<FilaEstado> estados);

    void recordStateChanges(List<FilaCambio> cambios);

    List<FilaEstado> loadAllStates();
}
