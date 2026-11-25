package co.edu.smartgrid.monolito.recepcion;

import co.edu.smartgrid.comun.estado.EventoCampo;
import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.monolito.eventos.CriticalEventManager;
import co.edu.smartgrid.monolito.procesamiento.TelemetryProcessor;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Las transacciones de la recepción: un lote (inserta las lecturas de forma idempotente, interpreta los eventos y
 * actualiza el estado) o un reporte de campo. Todo o nada: si algo falla no queda nada y el emisor reintenta.
 */
@Service
public class ProcesadorLote {

    private final TelemetryProcessor procesador;
    private final CriticalEventManager eventos;
    private final Timer tiempoInsercion;
    private final Timer tiempoEstado;

    public ProcesadorLote(TelemetryProcessor procesador, CriticalEventManager eventos, MeterRegistry metricas) {
        this.procesador = procesador;
        this.eventos = eventos;
        this.tiempoInsercion = Timer.builder("monolito.lote.procesamiento").tag("etapa", "insercion").register(metricas);
        this.tiempoEstado = Timer.builder("monolito.lote.procesamiento").tag("etapa", "estado").register(metricas);
    }

    /**
     * @param validos datagramas ya validados (los locks de sus transformadores están tomados)
     * @return los ids realmente insertados (nuevos)
     */
    @Transactional
    public Set<UUID> procesar(UUID loteId, Instant recibidoEn, List<Datagrama> validos) {
        Set<UUID> insertados = tiempoInsercion.record(() -> procesador.insertar(loteId, recibidoEn, validos));
        Set<UUID> yaVistos = new HashSet<>();
        List<Datagrama> nuevos = new ArrayList<>();
        for (Datagrama d : validos) {
            if (insertados.contains(d.id()) && yaVistos.add(d.id())) {
                nuevos.add(d);
            }
        }
        tiempoEstado.record(() -> eventos.procesarDatagramas(nuevos));
        return insertados;
    }

    /** @return true si el reporte era nuevo; false si ya se había recibido (duplicado) */
    @Transactional
    public boolean procesarReporte(ReporteCampo reporte, EventoCampo evento) {
        return eventos.procesarReporte(reporte, evento);
    }
}
