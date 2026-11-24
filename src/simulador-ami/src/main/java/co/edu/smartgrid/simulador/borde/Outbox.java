package co.edu.smartgrid.simulador.borde;

import java.util.List;
import java.util.UUID;

/**
 * Outbox de un dispositivo emisor (diagrama de despliegue): cada Macrometer tiene el suyo (de lotes) y cada
 * terminal de campo el suyo (de reportes). Un mensaje se guarda antes de enviarse y solo se borra al recibir
 * confirmación, así que sobrevive a un reinicio (con la implementación en archivo).
 *
 * @param <T> tipo de mensaje (lote de datagramas o reporte de campo; ver {@link TipoMensaje})
 */
public interface Outbox<T> {

    /** Guarda el mensaje como pendiente. */
    void persistBatch(T mensaje);

    /** Mensajes aún sin confirmar, del más antiguo al más reciente (al arrancar tras un reinicio). */
    List<T> fetchPending();

    /** Marca el mensaje como confirmado y lo elimina del outbox. */
    void markAck(UUID id);

    /** Cantidad de mensajes sin confirmar. */
    int pendientes();
}
