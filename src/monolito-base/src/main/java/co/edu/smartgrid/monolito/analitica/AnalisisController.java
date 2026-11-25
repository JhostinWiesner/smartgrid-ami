package co.edu.smartgrid.monolito.analitica;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Análisis anual y resultados de R7, expuestos hacia la COD (ADR 0014). {@code POST} responde 202 con el id y corre en un
 * hilo propio; una segunda corrida simultánea da 409. Permisos: ver {@code SeguridadConfig}.
 */
@RestController
public class AnalisisController {

    private final AnalisisService servicio;
    private final AnalisisRepository repo;

    public AnalisisController(AnalisisService servicio, AnalisisRepository repo) {
        this.servicio = servicio;
        this.repo = repo;
    }

    @PostMapping(path = "/api/v1/analisis", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> lanzar() {
        UUID id = servicio.iniciar();
        return ResponseEntity.accepted().body(Map.of("ejecucionId", id, "estado", "EN_CURSO"));
    }

    @GetMapping("/api/v1/analisis")
    public List<Map<String, Object>> listar() {
        return repo.listar().stream().map(this::estado).toList();
    }

    @GetMapping("/api/v1/analisis/{id}")
    public Map<String, Object> estado(@PathVariable UUID id) {
        return estado(ejecucion(id));
    }

    @GetMapping("/api/v1/analisis/{id}/balance")
    public Map<String, Object> balance(@PathVariable UUID id, @RequestParam(defaultValue = "transformador") String nivel,
                                       @RequestParam(required = false) String circuito,
                                       @RequestParam(required = false) String transformador,
                                       @RequestParam(required = false) String mes) {
        ejecucion(id);
        List<Map<String, Object>> filas = nivel.equals("circuito") ? repo.balanceCircuitos(id, circuito, mes)
                : repo.balanceTransformadores(id, circuito, transformador, mes);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ejecucionId", id);
        r.put("nivel", nivel);
        r.put("filas", filas);
        return r;
    }

    @GetMapping("/api/v1/analisis/{id}/criticos")
    public Map<String, Object> criticos(@PathVariable UUID id) {
        ejecucion(id);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ejecucionId", id);
        r.put("criticos", repo.criticos(id));
        return r;
    }

    private AnalisisRepository.Ejecucion ejecucion(UUID id) {
        return repo.buscar(id).orElseThrow(() -> new NoEncontrado(id));
    }

    private Map<String, Object> estado(AnalisisRepository.Ejecucion e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ejecucionId", e.id());
        m.put("implementacion", e.implementacion());
        m.put("trabajadores", e.trabajadores());
        m.put("estado", e.estado());
        m.put("inicio", e.inicio());
        m.put("fin", e.fin());
        m.put("duracionSegundos", e.fin() == null ? null : Duration.between(e.inicio(), e.fin()).toMillis() / 1000.0);
        long enCurso = servicio.procesadas(e.id());
        m.put("lecturas", e.lecturas() != null ? e.lecturas() : (enCurso >= 0 ? enCurso : null));
        m.put("error", e.error());
        return m;
    }

    static class NoEncontrado extends RuntimeException {
        NoEncontrado(UUID id) {
            super("Ejecución inexistente: " + id);
        }
    }

    @ExceptionHandler(AnalisisService.EnCurso.class)
    ResponseEntity<Map<String, String>> enCurso(AnalisisService.EnCurso e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", e.getMessage()));
    }

    @ExceptionHandler(NoEncontrado.class)
    ResponseEntity<Map<String, String>> noEncontrado(NoEncontrado e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
    }
}
