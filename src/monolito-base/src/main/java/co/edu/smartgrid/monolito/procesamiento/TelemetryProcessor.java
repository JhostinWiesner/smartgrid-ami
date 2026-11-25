package co.edu.smartgrid.monolito.procesamiento;

import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.monolito.persistencia.LecturaRepository;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * TelemetryProcessor: inserta las lecturas ya validadas, de forma idempotente por {@code datagrama_id}
 * ({@code ON CONFLICT DO NOTHING}). Devuelve cuáles eran nuevas; las demás son duplicados.
 */
@Component
public class TelemetryProcessor {

    private final LecturaRepository lecturas;

    public TelemetryProcessor(LecturaRepository lecturas) {
        this.lecturas = lecturas;
    }

    /** Debe llamarse dentro de la transacción del lote. */
    public Set<UUID> insertar(UUID loteId, Instant recibidoEn, List<Datagrama> validos) {
        return lecturas.insertarNuevas(loteId, recibidoEn, validos);
    }
}
