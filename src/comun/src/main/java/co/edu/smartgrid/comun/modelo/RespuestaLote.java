package co.edu.smartgrid.comun.modelo;

import java.util.List;
import java.util.UUID;

/** Respuesta de POST /api/v1/datagramas/lote: cada datagrama queda aceptado, duplicado o rechazado. */
public record RespuestaLote(UUID loteId, List<UUID> aceptados, List<UUID> duplicados, List<Rechazo> rechazados) {

    /** {@code id} puede ser nulo si el datagrama no tenía un id legible. */
    public record Rechazo(UUID id, String motivo) { }

    public RespuestaLote {
        aceptados = List.copyOf(aceptados);
        duplicados = List.copyOf(duplicados);
        rechazados = List.copyOf(rechazados);
    }
}
