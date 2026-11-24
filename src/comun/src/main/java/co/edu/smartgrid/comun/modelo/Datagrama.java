package co.edu.smartgrid.comun.modelo;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Datagrama AMI según docs/contrato-datagrama.md. */
public record Datagrama(
        UUID id,
        String medidorId,
        String transformadorId,
        Instant timestamp,
        BigDecimal voltajeRms,
        BigDecimal potenciaActivaKw,
        BigDecimal energiaAcumuladaKwh,
        String codigoEvento,
        Instant emitidoEn) {
}
