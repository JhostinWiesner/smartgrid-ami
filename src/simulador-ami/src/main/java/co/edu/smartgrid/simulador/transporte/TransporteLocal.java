package co.edu.smartgrid.simulador.transporte;

import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.LoteDatagramas;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.comun.modelo.RespuestaLote;
import co.edu.smartgrid.comun.modelo.RespuestaReporte;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Base de los transportes sin backend (archivo y consola): confirman todo, detectan duplicados por id
 * (idempotencia) y delegan la salida en las subclases.
 */
abstract class TransporteLocal implements Transporte {

    private final Set<UUID> vistos = new HashSet<>();

    protected abstract void escribirLote(LoteDatagramas lote) throws IOException;

    protected abstract void escribirReporte(ReporteCampo reporte) throws IOException;

    @Override
    public final synchronized RespuestaLote enviarLote(LoteDatagramas lote) throws IOException {
        List<UUID> aceptados = new ArrayList<>();
        List<UUID> duplicados = new ArrayList<>();
        for (Datagrama d : lote.datagramas()) {
            (vistos.add(d.id()) ? aceptados : duplicados).add(d.id());
        }
        escribirLote(lote);
        return new RespuestaLote(lote.loteId(), aceptados, duplicados, List.of());
    }

    @Override
    public final synchronized RespuestaReporte enviarReporte(ReporteCampo reporte) throws IOException {
        boolean nuevo = vistos.add(reporte.id());
        escribirReporte(reporte);
        return new RespuestaReporte(reporte.id(), nuevo ? "ACEPTADO" : "DUPLICADO", null);
    }
}
