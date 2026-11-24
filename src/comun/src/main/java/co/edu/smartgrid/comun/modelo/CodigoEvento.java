package co.edu.smartgrid.comun.modelo;

import java.util.Objects;

/** Código de evento de un datagrama (NORMAL, LAST_GASP, ...). Extensible por configuración. */
public record CodigoEvento(String valor) {

    /** Código con el que se registra un evento cuyo código no está en la configuración (ADR 0008). */
    public static final String DESCONOCIDO = "CODIGO_DESCONOCIDO";

    public CodigoEvento {
        Objects.requireNonNull(valor, "valor");
    }
}
