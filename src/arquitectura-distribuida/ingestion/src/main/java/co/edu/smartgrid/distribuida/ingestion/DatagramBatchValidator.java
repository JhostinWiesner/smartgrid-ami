package co.edu.smartgrid.distribuida.ingestion;

import co.edu.smartgrid.comun.energia.Potencia;
import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.comun.topologia.Topologia;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * DatagramBatchValidator: valida datagramas y reportes de campo usando las mismas reglas que el monolito
 * ({@link Topologia} y {@link CatalogoEventosCampo}, RF1.2, ADR 0008).
 */
public class DatagramBatchValidator {

    private static final BigDecimal MAX_VOLTAJE = new BigDecimal("99999");
    private static final BigDecimal MAX_ENERGIA = new BigDecimal("99999999999");

    private final Topologia topologia;
    private final CatalogoEventosCampo catalogo;

    public DatagramBatchValidator(Topologia topologia, CatalogoEventosCampo catalogo) {
        this.topologia = topologia;
        this.catalogo = catalogo;
    }

    public Optional<String> validateDatagram(Datagrama d) {
        if (d.id() == null) {
            return Optional.of("id ausente");
        }
        if (isBlank(d.medidorId())) {
            return Optional.of("medidorId ausente");
        }
        if (isBlank(d.transformadorId())) {
            return Optional.of("transformadorId ausente");
        }
        if (d.timestamp() == null) {
            return Optional.of("timestamp ausente");
        }
        if (d.emitidoEn() == null) {
            return Optional.of("emitidoEn ausente");
        }
        if (d.voltajeRms() == null || d.potenciaActivaKw() == null || d.energiaAcumuladaKwh() == null) {
            return Optional.of("voltajeRms, potenciaActivaKw y energiaAcumuladaKwh son obligatorios");
        }
        if (isBlank(d.codigoEvento())) {
            return Optional.of("codigoEvento ausente");
        }
        if (!topologia.admiteDispositivo(d.medidorId(), d.transformadorId())) {
            if (topologia.dispositivo(d.medidorId()).isPresent()) {
                return Optional.of("el dispositivo " + d.medidorId() + " no pertenece al transformador "
                        + d.transformadorId());
            }
            return Optional.of("medidorId desconocido: " + d.medidorId());
        }
        if (d.voltajeRms().abs().compareTo(MAX_VOLTAJE) > 0
                || d.energiaAcumuladaKwh().abs().compareTo(MAX_ENERGIA) > 0) {
            return Optional.of("valor fuera de rango (voltajeRms o energiaAcumuladaKwh)");
        }
        try {
            Math.toIntExact(Potencia.vatios(d.potenciaActivaKw()));
        } catch (ArithmeticException e) {
            return Optional.of("potenciaActivaKw fuera de rango");
        }
        return Optional.empty();
    }

    public Optional<String> validateFieldReport(ReporteCampo r) {
        if (r.id() == null) {
            return Optional.of("id ausente");
        }
        if (isBlank(r.cuadrillaId())) {
            return Optional.of("cuadrillaId ausente");
        }
        if (isBlank(r.transformadorId())) {
            return Optional.of("transformadorId ausente");
        }
        if (isBlank(r.tipoEventoCampo())) {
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

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
