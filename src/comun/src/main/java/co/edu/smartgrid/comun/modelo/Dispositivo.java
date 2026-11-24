package co.edu.smartgrid.comun.modelo;

/**
 * Medidor inteligente o macromedidor. Para el macromedidor {@code tipoUsuario} y {@code estrato} son nulos.
 */
public record Dispositivo(String id, String transformadorId, TipoDispositivo tipo, String tipoUsuario,
                          Integer estrato) {
}
