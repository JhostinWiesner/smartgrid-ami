package co.edu.smartgrid.distribuida.worker;

import co.edu.smartgrid.comun.energia.PotenciaMensual;

import java.util.List;

/** Lee la partición de un mes y devuelve la suma de potencia en vatios por dispositivo. */
public interface LectorParticion {

    /** @param sumas suma mensual por dispositivo; @param filas lecturas recorridas */
    record Parcial(List<PotenciaMensual> sumas, long filas) { }

    Parcial leer(int mes) throws Exception;
}
