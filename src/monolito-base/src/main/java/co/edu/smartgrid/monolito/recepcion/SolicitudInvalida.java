package co.edu.smartgrid.monolito.recepcion;

/** La petición completa es inválida (JSON, lote vacío o demasiado grande): responde 400 y el emisor no reintenta. */
public class SolicitudInvalida extends RuntimeException {

    public SolicitudInvalida(String mensaje) {
        super(mensaje);
    }
}
