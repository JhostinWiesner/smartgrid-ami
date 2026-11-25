package co.edu.smartgrid.comun.modelo;

import java.math.BigDecimal;
import java.util.List;

public record Transformador(String id, String circuitoId, String macromedidorId, BigDecimal capacidadKva,
                            double latitud, double longitud, String barrio, List<String> medidorIds) {

    public Transformador {
        medidorIds = List.copyOf(medidorIds);
    }
}
