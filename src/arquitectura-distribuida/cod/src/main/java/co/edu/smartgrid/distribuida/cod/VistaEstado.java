package co.edu.smartgrid.distribuida.cod;

import java.time.Instant;
import java.util.List;

/** Vista del estado de la red enviada a la consola del COD (JSON y eventos SSE). */
public record VistaEstado(Instant generadoEn, String alcance, String usuario, List<Circuito> circuitos) {

    public record Circuito(String id, String nombre, String zona, String estado, Instant desde,
                           List<Transformador> transformadores) { }

    public record Transformador(String id, String barrio, double capacidadKva, double latitud, double longitud,
                                String estado, Instant desde) { }
}
