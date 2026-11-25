package co.edu.smartgrid.monolito.procesamiento;

import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.comun.topologia.Topologia;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Validación de un reporte de campo: el terminal envía solo un código del catálogo cerrado (R1); texto libre o un
 * código desconocido se rechaza, a diferencia de un código de evento de un datagrama (ADR 0008). El transformador y el
 * medidor deben existir tal cual están en la {@link Topologia} (sin normalizar ids).
 */
@Component
public class ValidadorReportes {

    private final Topologia topologia;
    private final CatalogoEventosCampo catalogo;

    public ValidadorReportes(Topologia topologia, CatalogoEventosCampo catalogo) {
        this.topologia = topologia;
        this.catalogo = catalogo;
    }

    /** @return el motivo del rechazo, o vacío si el reporte es válido */
    public Optional<String> motivoDeRechazo(ReporteCampo r) {
        if (r.id() == null) {
            return Optional.of("id ausente");
        }
        if (r.cuadrillaId() == null || r.cuadrillaId().isBlank()) {
            return Optional.of("cuadrillaId ausente");
        }
        if (r.transformadorId() == null || r.transformadorId().isBlank()) {
            return Optional.of("transformadorId ausente");
        }
        if (r.tipoEventoCampo() == null || r.tipoEventoCampo().isBlank()) {
            return Optional.of("tipoEventoCampo ausente");
        }
        if (r.ocurridoEn() == null || r.emitidoEn() == null) {
            return Optional.of("ocurridoEn y emitidoEn son obligatorios");
        }
        if (catalogo.buscar(r.tipoEventoCampo()).isEmpty()) {
            return Optional.of("tipoEventoCampo fuera del catálogo: " + r.tipoEventoCampo());
        }
        if (!topologia.existeTransformador(r.transformadorId())) {
            return Optional.of("transformador inexistente: " + r.transformadorId());
        }
        if (r.medidorId() != null && !topologia.admiteDispositivo(r.medidorId(), r.transformadorId())) {
            return Optional.of("medidorId desconocido o de otro transformador: " + r.medidorId());
        }
        return Optional.empty();
    }
}
