package co.edu.smartgrid.comun.modelo;

import java.math.BigDecimal;
import java.util.List;

public record Circuito(String id, String nombre, String subestacionId, String zona, BigDecimal tensionNominalKv,
                       List<String> transformadorIds) {

    public Circuito {
        transformadorIds = List.copyOf(transformadorIds);
    }
}
