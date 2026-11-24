package co.edu.smartgrid.comun.estado;

import co.edu.smartgrid.comun.modelo.EstadoOperativo;

/**
 * Evento de campo del catálogo cerrado (R1): categoría, prioridad y efecto sobre el estado los asigna el
 * sistema, no el terminal. {@code textoDataset} es el texto original en eventos_cuadrillas.csv (puede ser vacío).
 */
public record EventoCampo(String codigo, String texto, String categoria, String prioridad, EstadoOperativo estado,
                          String textoDataset) {
}
