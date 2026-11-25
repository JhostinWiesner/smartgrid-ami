package co.edu.smartgrid.comun.modelo;

/**
 * Medidor inteligente o macromedidor. Para el macromedidor {@code tipoUsuario}, {@code estrato}, {@code latitud} y
 * {@code longitud} son nulos (se ubica con su transformador).
 */
public record Dispositivo(String id, String transformadorId, TipoDispositivo tipo, String tipoUsuario,
                          Integer estrato, Double latitud, Double longitud) {
}
