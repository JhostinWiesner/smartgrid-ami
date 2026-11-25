package co.edu.smartgrid.monolito.procesamiento;

import co.edu.smartgrid.comun.energia.Potencia;
import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.topologia.Topologia;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Validación de un datagrama (RF1.2): campos presentes y en rango de las columnas, y dispositivo existente en la
 * {@link Topologia} tal cual (sin normalizar ids) o medidor sintético {@code SYN-*} de un transformador existente.
 * Un código de evento no configurado NO se rechaza (ADR 0008).
 */
@Component
public class ValidadorDatagramas {

    private static final BigDecimal MAX_VOLTAJE = new BigDecimal("99999");          // numeric(6,1)
    private static final BigDecimal MAX_ENERGIA = new BigDecimal("99999999999");    // numeric(14,3)

    private final Topologia topologia;

    public ValidadorDatagramas(Topologia topologia) {
        this.topologia = topologia;
    }

    /** @return el motivo del rechazo, o vacío si el datagrama es válido */
    public Optional<String> motivoDeRechazo(Datagrama d) {
        if (d.id() == null) {
            return Optional.of("id ausente");
        }
        if (vacio(d.medidorId())) {
            return Optional.of("medidorId ausente");
        }
        if (vacio(d.transformadorId())) {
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
        if (vacio(d.codigoEvento())) {
            return Optional.of("codigoEvento ausente");
        }
        if (!topologia.admiteDispositivo(d.medidorId(), d.transformadorId())) {
            if (topologia.dispositivo(d.medidorId()).isPresent()) {
                return Optional.of("el dispositivo " + d.medidorId() + " no pertenece al transformador "
                        + d.transformadorId());
            }
            return Optional.of("medidorId desconocido: " + d.medidorId());
        }
        if (d.voltajeRms().abs().compareTo(MAX_VOLTAJE) > 0 || d.energiaAcumuladaKwh().abs().compareTo(MAX_ENERGIA) > 0) {
            return Optional.of("valor fuera de rango (voltajeRms o energiaAcumuladaKwh)");
        }
        try {
            Math.toIntExact(Potencia.vatios(d.potenciaActivaKw()));
        } catch (ArithmeticException e) {
            return Optional.of("potenciaActivaKw fuera de rango");
        }
        return Optional.empty();
    }

    private static boolean vacio(String s) {
        return s == null || s.isBlank();
    }
}
