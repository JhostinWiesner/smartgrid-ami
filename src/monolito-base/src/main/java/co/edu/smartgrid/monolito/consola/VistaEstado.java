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

    /**
     * {@code causaId} y {@code causaEmitidoEn}: id y {@code emitidoEn} del datagrama (o reporte de campo) que causó el
     * estado vigente; nulos si no se conocen (p. ej. el estado se cargó de la base al arrancar). Sirven para medir la
     * latencia de notificación (E3).
     */
    public record Circuito(String id, String nombre, String zona, String estado, Instant desde,
                           List<Transformador> transformadores, String causaId, Instant causaEmitidoEn) { }

    public record Transformador(String id, String barrio, double capacidadKva, double latitud, double longitud,
                                String estado, Instant desde, String causaId, Instant causaEmitidoEn) { }
}
