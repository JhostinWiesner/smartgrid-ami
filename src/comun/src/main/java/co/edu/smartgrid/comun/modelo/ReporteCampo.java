package co.edu.smartgrid.comun.modelo;

import java.time.Instant;
import java.util.UUID;

/**
 * Reporte de campo según docs/contrato-datagrama.md. {@code medidorId} y {@code referenciaExterna} son
 * opcionales (pueden ser nulos).
 */
public record ReporteCampo(
        UUID id,
        String cuadrillaId,
        String transformadorId,
        String medidorId,
        String tipoEventoCampo,
        Instant ocurridoEn,
        Instant emitidoEn,
        String referenciaExterna) {
}
