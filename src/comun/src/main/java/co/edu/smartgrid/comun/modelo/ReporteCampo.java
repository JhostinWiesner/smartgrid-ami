package co.edu.smartgrid.comun.modelo;

import java.time.Instant;
import java.util.UUID;

/**
 * Reporte de campo según docs/contrato-datagrama.md. {@code medidorId}, {@code referenciaExterna} y
 * {@code fechaOriginal} son opcionales (pueden ser nulos). {@code fechaOriginal} es solo trazabilidad: la fecha
 * histórica del dataset cuando el simulador reproduce {@code eventos_cuadrillas.csv} (el {@code ocurridoEn} es el
 * instante simulado de emisión); la ingesta no la usa para calcular el estado.
 */
public record ReporteCampo(
        UUID id,
        String cuadrillaId,
        String transformadorId,
        String medidorId,
        String tipoEventoCampo,
        Instant ocurridoEn,
        Instant emitidoEn,
        String referenciaExterna,
        Instant fechaOriginal) {

    /** Sin fecha original (reportes que no vienen del dataset). */
    public ReporteCampo(UUID id, String cuadrillaId, String transformadorId, String medidorId, String tipoEventoCampo,
                        Instant ocurridoEn, Instant emitidoEn, String referenciaExterna) {
        this(id, cuadrillaId, transformadorId, medidorId, tipoEventoCampo, ocurridoEn, emitidoEn, referenciaExterna,
                null);
    }
}
