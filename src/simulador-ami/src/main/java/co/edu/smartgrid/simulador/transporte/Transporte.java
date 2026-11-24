package co.edu.smartgrid.simulador.transporte;

import co.edu.smartgrid.comun.modelo.LoteDatagramas;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.comun.modelo.RespuestaLote;
import co.edu.smartgrid.comun.modelo.RespuestaReporte;

import java.io.IOException;

/**
 * Transporte hacia la ingesta. El contrato no depende de él (docs/contrato-datagrama.md). Un fallo transitorio
 * (red, 5xx) se señala con {@link IOException}; uno permanente (400) con {@link TransporteException}.
 */
public interface Transporte extends AutoCloseable {

    RespuestaLote enviarLote(LoteDatagramas lote) throws IOException;

    RespuestaReporte enviarReporte(ReporteCampo reporte) throws IOException;

    @Override
    default void close() { }
}
