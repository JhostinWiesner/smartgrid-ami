package co.edu.smartgrid.comun.modelo;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Lote de datagramas según docs/contrato-datagrama.md. */
public record LoteDatagramas(UUID loteId, Instant emitidoEn, List<Datagrama> datagramas) {

    /**
     * Máximo de datagramas por lote (inclusive). Un lote mayor se rechaza completo con 400, que el emisor trata como
     * rechazo permanente: por eso los emisores nunca deben superarlo.
     */
    public static final int TAMANO_MAXIMO = 1000;

    public LoteDatagramas {
        datagramas = List.copyOf(datagramas);
    }
}
