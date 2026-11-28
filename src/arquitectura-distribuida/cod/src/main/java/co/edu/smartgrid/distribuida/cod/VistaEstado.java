package co.edu.smartgrid.distribuida.cod;

import java.time.Instant;
import java.util.List;

/** Vista del estado de la red enviada a la consola del COD (JSON y eventos SSE). */
public record VistaEstado(Instant generadoEn, String alcance, String usuario, List<Circuito> circuitos) {

    /**
     * {@code causaId} y {@code causaEmitidoEn} son el id y el {@code emitidoEn} del datagrama (o reporte de campo) que
     * causó el estado vigente; nulos si no se conocen (p. ej. estado recibido en un snapshot). Sirven para medir la
     * latencia de notificación (E3).
     */
    public record Circuito(String id, String nombre, String zona, String estado, Instant desde,
                           List<Transformador> transformadores, String causaId, Instant causaEmitidoEn) { }

    public record Transformador(String id, String barrio, double capacidadKva, double latitud, double longitud,
                                String estado, Instant desde, String causaId, Instant causaEmitidoEn) { }
}
