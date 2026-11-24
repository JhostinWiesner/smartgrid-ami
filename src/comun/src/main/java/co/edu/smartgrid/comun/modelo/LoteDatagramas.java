package co.edu.smartgrid.comun.modelo;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Lote de datagramas según docs/contrato-datagrama.md. */
public record LoteDatagramas(UUID loteId, Instant emitidoEn, List<Datagrama> datagramas) {

    public LoteDatagramas {
        datagramas = List.copyOf(datagramas);
    }
}
