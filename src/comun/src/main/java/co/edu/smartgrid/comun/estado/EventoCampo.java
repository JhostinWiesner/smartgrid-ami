package co.edu.smartgrid.comun.estado;

import co.edu.smartgrid.comun.modelo.EstadoOperativo;
import co.edu.smartgrid.comun.modelo.Retencion;

/**
 * Evento de campo del catálogo cerrado (R1): categoría, prioridad, efecto sobre el estado y retención los asigna el
 * sistema, no el terminal. {@code textoDataset} es el texto original en eventos_cuadrillas.csv (puede ser vacío).
 */
public record EventoCampo(String codigo, String texto, String categoria, String prioridad, EstadoOperativo estado,
                          Retencion retencion, String textoDataset) {
}
