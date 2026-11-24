package co.edu.smartgrid.simulador;

import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.LoteDatagramas;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.comun.modelo.RespuestaLote;
import co.edu.smartgrid.comun.modelo.RespuestaReporte;
import co.edu.smartgrid.simulador.transporte.Transporte;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/** Transporte en memoria para pruebas: registra lo recibido y puede fallar las primeras N veces. */
final class TransporteDePrueba implements Transporte {

    final List<LoteDatagramas> lotes = Collections.synchronizedList(new ArrayList<>());
    final List<ReporteCampo> reportes = Collections.synchronizedList(new ArrayList<>());
    final AtomicInteger llamadas = new AtomicInteger();
    private final Set<UUID> vistos = new HashSet<>();
    private final int fallosIniciales;

    TransporteDePrueba() {
        this(0);
    }

    TransporteDePrueba(int fallosIniciales) {
        this.fallosIniciales = fallosIniciales;
    }

    @Override
    public synchronized RespuestaLote enviarLote(LoteDatagramas lote) throws IOException {
        if (llamadas.incrementAndGet() <= fallosIniciales) {
            throw new IOException("fallo simulado");
        }
        lotes.add(lote);
        List<UUID> aceptados = new ArrayList<>();
        List<UUID> duplicados = new ArrayList<>();
        for (Datagrama d : lote.datagramas()) {
            (vistos.add(d.id()) ? aceptados : duplicados).add(d.id());
        }
        return new RespuestaLote(lote.loteId(), aceptados, duplicados, List.of());
    }

    @Override
    public synchronized RespuestaReporte enviarReporte(ReporteCampo reporte) throws IOException {
        if (llamadas.incrementAndGet() <= fallosIniciales) {
            throw new IOException("fallo simulado");
        }
        reportes.add(reporte);
        return new RespuestaReporte(reporte.id(), vistos.add(reporte.id()) ? "ACEPTADO" : "DUPLICADO", null);
    }

    List<Datagrama> datagramas() {
        synchronized (lotes) {
            return lotes.stream().flatMap(l -> l.datagramas().stream()).toList();
        }
    }
}
