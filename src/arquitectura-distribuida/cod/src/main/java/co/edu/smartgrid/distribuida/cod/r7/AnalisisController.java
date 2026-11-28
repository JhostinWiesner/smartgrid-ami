package co.edu.smartgrid.distribuida.cod.r7;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import smartgrid.analytics.AnalysisInProgressException;
import smartgrid.analytics.CircuitBalanceRow;
import smartgrid.analytics.CriticalRow;
import smartgrid.analytics.ExecutionNotFoundException;
import smartgrid.analytics.ExecutionState;
import smartgrid.analytics.TransformerBalanceRow;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Análisis anual y resultados de R7 expuestos a los analistas (ADR 0014): el mismo contrato HTTP y el mismo JSON que el monolito,
 * sobre el {@code ReportsService} del nodo Analytics. {@code POST} responde 202; una segunda corrida simultánea, 409; si el
 * nodo de analítica no responde, 503.
 */
@RestController
public class AnalisisController {

    private final ResultadosR7 resultados;

    public AnalisisController(ResultadosR7 resultados) {
        this.resultados = resultados;
    }

    @PostMapping(path = "/api/v1/analisis", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> lanzar() throws AnalysisInProgressException {
        String id = resultados.iniciar();
        return ResponseEntity.accepted().body(Map.of("ejecucionId", id, "estado", "EN_CURSO"));
    }

    @GetMapping("/api/v1/analisis")
    public List<Map<String, Object>> listar() {
        return resultados.ejecuciones().stream().map(AnalisisController::estado).toList();
    }

    @GetMapping("/api/v1/analisis/{id}")
    public Map<String, Object> estado(@PathVariable String id) throws ExecutionNotFoundException {
        return estado(resultados.ejecucion(id));
    }

    @GetMapping("/api/v1/analisis/{id}/balance")
    public Map<String, Object> balance(@PathVariable String id, @RequestParam(defaultValue = "transformador") String nivel,
                                       @RequestParam(required = false) String circuito,
                                       @RequestParam(required = false) String transformador,
                                       @RequestParam(required = false) String mes) throws ExecutionNotFoundException {
        List<Map<String, Object>> filas = nivel.equals("circuito")
                ? resultados.balanceCircuitos(id, circuito, mes).stream().map(AnalisisController::fila).toList()
                : resultados.balanceTransformadores(id, circuito, transformador, mes).stream()
                        .map(AnalisisController::fila).toList();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ejecucionId", id);
        r.put("nivel", nivel);
        r.put("filas", filas);
        return r;
    }

    @GetMapping("/api/v1/analisis/{id}/criticos")
    public Map<String, Object> criticos(@PathVariable String id) throws ExecutionNotFoundException {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ejecucionId", id);
        r.put("criticos", resultados.criticos(id).stream().map(AnalisisController::fila).toList());
        return r;
    }

    // ---- conversión al JSON del monolito ------------------------------------------------------------------------

    static Map<String, Object> estado(ExecutionState e) {
        Instant inicio = Instant.parse(e.startedAt);
        Instant fin = e.finishedAt.isEmpty() ? null : Instant.parse(e.finishedAt);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ejecucionId", e.executionId);
        m.put("implementacion", e.implementation);
        m.put("trabajadores", e.workers);
        m.put("estado", e.state);
        m.put("inicio", inicio);
        m.put("fin", fin);
        m.put("duracionSegundos", fin == null ? null : Duration.between(inicio, fin).toMillis() / 1000.0);
        m.put("lecturas", e.readings < 0 ? null : e.readings);
        m.put("error", e.error.isEmpty() ? null : e.error);
        return m;
    }

    private static Map<String, Object> fila(TransformerBalanceRow f) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("transformador_id", f.transformerId);
        m.put("circuito_id", f.circuitId);
        m.put("mes", f.month);
        m.put("energia_inyectada_kwh", decimal(f.injectedKwh));
        m.put("energia_registrada_kwh", decimal(f.registeredKwh));
        m.put("perdidas_kwh", decimal(f.lossesKwh));
        m.put("porcentaje_perdidas", decimal(f.lossPercent));
        m.put("clasificacion", f.classification.isEmpty() ? null : f.classification);
        m.put("calidad", f.quality);
        return m;
    }

    private static Map<String, Object> fila(CircuitBalanceRow f) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("circuito_id", f.circuitId);
        m.put("mes", f.month);
        m.put("energia_inyectada_kwh", decimal(f.injectedKwh));
        m.put("energia_registrada_kwh", decimal(f.registeredKwh));
        m.put("perdidas_kwh", decimal(f.lossesKwh));
        m.put("porcentaje_perdidas", decimal(f.lossPercent));
        return m;
    }

    private static Map<String, Object> fila(CriticalRow f) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("tipo_elemento", f.elementType);
        m.put("elemento_id", f.elementId);
        m.put("primer_mes", f.firstMonth);
        m.put("meses_alto_riesgo", f.highRiskMonths);
        return m;
    }

    private static BigDecimal decimal(String s) {
        return s == null || s.isEmpty() ? null : new BigDecimal(s);
    }

    // ---- errores ------------------------------------------------------------------------------------------------

    @ExceptionHandler(AnalysisInProgressException.class)
    ResponseEntity<Map<String, String>> enCurso(AnalysisInProgressException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", e.reason));
    }

    @ExceptionHandler(ExecutionNotFoundException.class)
    ResponseEntity<Map<String, String>> noEncontrado(ExecutionNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.reason));
    }

    @ExceptionHandler(ResultadosR7.NoDisponible.class)
    ResponseEntity<Map<String, String>> noDisponible(ResultadosR7.NoDisponible e) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("error", e.getMessage()));
    }
}
