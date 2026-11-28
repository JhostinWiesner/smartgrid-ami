package co.edu.smartgrid.distribuida.cod.r7;

import smartgrid.analytics.AnalysisInProgressException;
import smartgrid.analytics.CircuitBalanceRow;
import smartgrid.analytics.CriticalRow;
import smartgrid.analytics.ExecutionNotFoundException;
import smartgrid.analytics.ExecutionState;
import smartgrid.analytics.TransformerBalanceRow;

import java.util.List;

/** Lo que la COD necesita del nodo de analítica (ADR 0014): lanzar el análisis y consultar sus resultados. */
public interface ResultadosR7 {

    /** El nodo de analítica no responde o no está configurado: la API contesta 503. */
    class NoDisponible extends RuntimeException {
        public NoDisponible(String mensaje, Throwable causa) {
            super(mensaje, causa);
        }
    }

    String iniciar() throws AnalysisInProgressException;

    ExecutionState ejecucion(String id) throws ExecutionNotFoundException;

    List<ExecutionState> ejecuciones();

    List<TransformerBalanceRow> balanceTransformadores(String id, String circuito, String transformador, String mes)
            throws ExecutionNotFoundException;

    List<CircuitBalanceRow> balanceCircuitos(String id, String circuito, String mes) throws ExecutionNotFoundException;

    List<CriticalRow> criticos(String id) throws ExecutionNotFoundException;
}
