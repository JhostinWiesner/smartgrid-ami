package co.edu.smartgrid.comun.usuarios;

/** Operador y su circuito asignado ({@code config/operadores.csv}). */
public record OperadorConfig(String operadorId, String nombre, String circuitoId) {
}
