package co.edu.smartgrid.simulador.transporte;

import java.io.IOException;

/** Fallo del transporte. {@code permanente}: la ingesta rechazó la petición completa (4xx); no se reintenta. */
public class TransporteException extends IOException {

    private final boolean permanente;

    public TransporteException(String mensaje, boolean permanente) {
        super(mensaje);
        this.permanente = permanente;
    }

    public boolean permanente() {
        return permanente;
    }
}
