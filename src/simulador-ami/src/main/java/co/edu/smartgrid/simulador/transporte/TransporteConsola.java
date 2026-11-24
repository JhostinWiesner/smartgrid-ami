package co.edu.smartgrid.simulador.transporte;

import co.edu.smartgrid.comun.modelo.LoteDatagramas;
import co.edu.smartgrid.comun.modelo.ReporteCampo;

import java.io.IOException;
import java.io.PrintStream;

/** Imprime un resumen por lote y por reporte (o el JSON completo con {@code verboso}) para probar sin backend. */
public final class TransporteConsola extends TransporteLocal {

    private final PrintStream salida;
    private final boolean verboso;

    public TransporteConsola(PrintStream salida, boolean verboso) {
        this.salida = salida;
        this.verboso = verboso;
    }

    @Override
    protected void escribirLote(LoteDatagramas lote) throws IOException {
        if (verboso) {
            salida.println(Json.mapper().writeValueAsString(lote));
        } else {
            var primero = lote.datagramas().get(0);
            salida.printf("[lote] %s transformador=%s datagramas=%d ts=%s%n", lote.loteId(),
                    primero.transformadorId(), lote.datagramas().size(), primero.timestamp());
        }
    }

    @Override
    protected void escribirReporte(ReporteCampo reporte) throws IOException {
        if (verboso) {
            salida.println(Json.mapper().writeValueAsString(reporte));
        } else {
            salida.printf("[reporte] %s cuadrilla=%s transformador=%s tipo=%s%n", reporte.id(),
                    reporte.cuadrillaId(), reporte.transformadorId(), reporte.tipoEventoCampo());
        }
    }
}
