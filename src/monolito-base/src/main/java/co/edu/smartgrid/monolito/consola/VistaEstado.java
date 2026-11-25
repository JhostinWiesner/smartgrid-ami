package co.edu.smartgrid.monolito.consola;

import java.time.Instant;
import java.util.List;

/**
 * Respuesta de {@code GET /api/v1/estado}: los circuitos visibles para la sesión, con sus transformadores y estados.
 * Los instantes van en UTC (ISO-8601); la consola los presenta en America/Bogota (ADR 0005).
 *
 * @param alcance OPERADOR (solo sus circuitos asignados) o RED (toda la red, administrador)
 */
public record VistaEstado(Instant generadoEn, String alcance, String usuario, List<Circuito> circuitos) {

    public record Circuito(String id, String nombre, String zona, String estado, Instant desde,
                           List<Transformador> transformadores) { }

    public record Transformador(String id, String barrio, double capacidadKva, double latitud, double longitud,
                                String estado, Instant desde) { }
}
