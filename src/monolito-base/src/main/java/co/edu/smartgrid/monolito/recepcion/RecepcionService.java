package co.edu.smartgrid.monolito.recepcion;

import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.comun.estado.EventoCampo;
import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.LoteDatagramas;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.comun.modelo.RespuestaLote;
import co.edu.smartgrid.comun.modelo.RespuestaReporte;
import co.edu.smartgrid.monolito.estado.BloqueosPorElemento;
import co.edu.smartgrid.monolito.procesamiento.ValidadorDatagramas;
import co.edu.smartgrid.monolito.procesamiento.ValidadorReportes;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Orquesta la recepción (IoT-Receiver): estructura, validación, lock de los transformadores, transacción y respuesta.
 * Es tolerante por elemento: un datagrama mal formado se rechaza (con {@code id: null} si no tiene un id legible) y no
 * impide aceptar los demás; la petición completa solo es inválida (400) si no es un lote.
 */
@Service
public class RecepcionService {

    private final ObjectMapper json;
    private final ValidadorDatagramas validador;
    private final ValidadorReportes validadorReportes;
    private final CatalogoEventosCampo catalogo;
    private final BloqueosPorElemento bloqueos;
    private final ProcesadorLote procesador;
    private final MeterRegistry metricas;
    private final Timer tiempoLote;
    private final Timer tiempoReporte;

    public RecepcionService(ObjectMapper json, ValidadorDatagramas validador, ValidadorReportes validadorReportes,
                            CatalogoEventosCampo catalogo, BloqueosPorElemento bloqueos, ProcesadorLote procesador,
                            MeterRegistry metricas) {
        this.json = json;
        this.validador = validador;
        this.validadorReportes = validadorReportes;
        this.catalogo = catalogo;
        this.bloqueos = bloqueos;
        this.procesador = procesador;
        this.metricas = metricas;
        // procesamiento de un lote completo (validación, locks, transacción y respuesta)
        this.tiempoLote = Timer.builder("monolito.lote.procesamiento").tag("etapa", "total")
                .publishPercentiles(0.5, 0.95, 0.99).register(metricas);
        this.tiempoReporte = Timer.builder("monolito.reporte.procesamiento").register(metricas);
    }

    // ---- lotes de datagramas -----------------------------------------------------------------------------------

    /**
     * @param cuerpo     lote JSON ({@code loteId}, {@code emitidoEn}, {@code datagramas})
     * @param recibidoEn instante en que el backend recibió el lote (lo fija el controlador al entrar)
     * @throws SolicitudInvalida si el cuerpo no es un lote válido (vacío, mayor de 1000 o sin {@code loteId})
     */
    public RespuestaLote recibirLote(JsonNode cuerpo, Instant recibidoEn) {
        return tiempoLote.record(() -> procesarLote(cuerpo, recibidoEn));
    }

    private RespuestaLote procesarLote(JsonNode cuerpo, Instant recibidoEn) {
        if (cuerpo == null || !cuerpo.isObject()) {
            throw new SolicitudInvalida("El cuerpo debe ser un objeto JSON con loteId, emitidoEn y datagramas");
        }
        UUID loteId = uuid(cuerpo.get("loteId")).orElseThrow(() -> new SolicitudInvalida("loteId ausente o inválido"));
        JsonNode lista = cuerpo.get("datagramas");
        if (lista == null || !lista.isArray() || lista.isEmpty()) {
            throw new SolicitudInvalida("datagramas debe ser una lista no vacía");
        }
        if (lista.size() > LoteDatagramas.TAMANO_MAXIMO) {
            throw new SolicitudInvalida("El lote tiene " + lista.size() + " datagramas; el máximo es "
                    + LoteDatagramas.TAMANO_MAXIMO);
        }

        List<Datagrama> parseados = new ArrayList<>();
        List<RespuestaLote.Rechazo> malformados = new ArrayList<>();
        for (JsonNode nodo : lista) {
            try {
                Datagrama d = json.treeToValue(nodo, Datagrama.class);
                if (d == null) {
                    malformados.add(new RespuestaLote.Rechazo(null, "datagrama vacío"));
                } else {
                    parseados.add(d);
                }
            } catch (JsonProcessingException | IllegalArgumentException e) {
                malformados.add(new RespuestaLote.Rechazo(uuid(nodo.get("id")).orElse(null), "datagrama mal formado"));
            }
        }
        return validarYProcesar(loteId, recibidoEn, parseados, malformados);
    }

    /**
     * Misma recepción para un transporte que ya entrega los datagramas tipados (ZeroC Ice): valida, clasifica,
     * persiste y actualiza el estado antes de volver, igual que el endpoint HTTP.
     *
     * @param malformados los que el transporte no pudo convertir (formato inválido); se responden como rechazados
     * @throws SolicitudInvalida si el lote está vacío o supera el máximo
     */
    public RespuestaLote recibirDatagramas(UUID loteId, List<Datagrama> parseados,
                                           List<RespuestaLote.Rechazo> malformados, Instant recibidoEn) {
        int total = parseados.size() + malformados.size();
        if (total == 0) {
            throw new SolicitudInvalida("datagramas debe ser una lista no vacía");
        }
        if (total > LoteDatagramas.TAMANO_MAXIMO) {
            throw new SolicitudInvalida("El lote tiene " + total + " datagramas; el máximo es "
                    + LoteDatagramas.TAMANO_MAXIMO);
        }
        return tiempoLote.record(() -> validarYProcesar(loteId, recibidoEn, parseados, malformados));
    }

    private RespuestaLote validarYProcesar(UUID loteId, Instant recibidoEn, List<Datagrama> parseados,
                                           List<RespuestaLote.Rechazo> malformados) {
        List<Datagrama> validos = new ArrayList<>();
        List<RespuestaLote.Rechazo> rechazados = new ArrayList<>(malformados);
        for (Datagrama d : parseados) {
            Optional<String> motivo = validador.motivoDeRechazo(d);
            if (motivo.isPresent()) {
                rechazados.add(new RespuestaLote.Rechazo(d.id(), motivo.get()));
            } else {
                validos.add(d);
            }
        }

        Set<UUID> insertados = validos.isEmpty() ? Set.of() : procesarConLocks(loteId, recibidoEn, validos);
        List<UUID> aceptados = new ArrayList<>();
        List<UUID> duplicados = new ArrayList<>();
        Set<UUID> reportados = new HashSet<>();
        for (Datagrama d : validos) {
            ((insertados.contains(d.id()) && reportados.add(d.id())) ? aceptados : duplicados).add(d.id());
        }
        metricas.counter("monolito.datagramas", "resultado", "aceptado").increment(aceptados.size());
        metricas.counter("monolito.datagramas", "resultado", "duplicado").increment(duplicados.size());
        metricas.counter("monolito.datagramas", "resultado", "rechazado").increment(rechazados.size());
        return new RespuestaLote(loteId, aceptados, duplicados, rechazados);
    }

    private Set<UUID> procesarConLocks(UUID loteId, Instant recibidoEn, List<Datagrama> validos) {
        Set<String> transformadores = new TreeSet<>();   // orden alfabético: sin interbloqueos
        validos.forEach(d -> transformadores.add(d.transformadorId()));
        return conLocks(transformadores, () -> procesador.procesar(loteId, recibidoEn, validos));
    }

    // ---- reportes de campo ---------------------------------------------------------------------------------------

    /**
     * Recibe un reporte de campo. Las validaciones de negocio (código fuera del catálogo, transformador o medidor
     * inexistente, campos ausentes) responden {@code RECHAZADO} con el motivo; el mismo {@code id} dos veces responde
     * {@code DUPLICADO}.
     *
     * @throws SolicitudInvalida si el cuerpo no es un objeto JSON
     */
    public RespuestaReporte recibirReporte(JsonNode cuerpo) {
        return tiempoReporte.record(() -> procesarReporte(cuerpo));
    }

    private RespuestaReporte procesarReporte(JsonNode cuerpo) {
        if (cuerpo == null || !cuerpo.isObject()) {
            throw new SolicitudInvalida("El cuerpo debe ser un reporte de campo (objeto JSON)");
        }
        ReporteCampo reporte;
        try {
            reporte = json.treeToValue(cuerpo, ReporteCampo.class);
        } catch (JsonProcessingException | IllegalArgumentException e) {
            return new RespuestaReporte(uuid(cuerpo.get("id")).orElse(null), "RECHAZADO", "reporte mal formado");
        }
        return procesarReporteParseado(reporte);
    }

    /** Misma recepción para un transporte que entrega el reporte tipado (ZeroC Ice). */
    public RespuestaReporte recibirReporte(ReporteCampo reporte) {
        return tiempoReporte.record(() -> procesarReporteParseado(reporte));
    }

    private RespuestaReporte procesarReporteParseado(ReporteCampo reporte) {
        Optional<String> motivo = validadorReportes.motivoDeRechazo(reporte);
        if (motivo.isPresent()) {
            return new RespuestaReporte(reporte.id(), "RECHAZADO", motivo.get());
        }
        EventoCampo evento = catalogo.buscar(reporte.tipoEventoCampo()).orElseThrow();
        boolean nuevo = conLocks(Set.of(reporte.transformadorId()), () -> procesador.procesarReporte(reporte, evento));
        return new RespuestaReporte(reporte.id(), nuevo ? "ACEPTADO" : "DUPLICADO", null);
    }

    // ---- utilidades ---------------------------------------------------------------------------------------------

    /** Ejecuta con los locks de los transformadores tomados (se espera que lleguen en orden alfabético). */
    private <T> T conLocks(Set<String> transformadores, java.util.function.Supplier<T> trabajo) {
        List<ReentrantLock> tomados = new ArrayList<>();
        try {
            for (String t : transformadores) {
                ReentrantLock lock = bloqueos.transformador(t);
                lock.lock();
                tomados.add(lock);
            }
            return trabajo.get();
        } finally {
            for (int i = tomados.size() - 1; i >= 0; i--) {
                tomados.get(i).unlock();
            }
        }
    }

    private static Optional<UUID> uuid(JsonNode nodo) {
        if (nodo == null || !nodo.isTextual()) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(nodo.asText()));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
