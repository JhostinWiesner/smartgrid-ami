package co.edu.smartgrid.distribuida.cod.r7;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.util.List;

/** Vista de R7 en la consola: lanzar el análisis y ver balance y críticos de cada ejecución. */
@Controller
public class ConsolaR7Controller {

    /** Fila de la tabla de ejecuciones (mismos nombres que la plantilla del monolito). */
    public record EjecucionVista(String id, String implementacion, String estado, String inicio, String fin,
                                 Long lecturas) { }

    private final ResultadosR7 resultados;

    public ConsolaR7Controller(ResultadosR7 resultados) {
        this.resultados = resultados;
    }

    @GetMapping("/consola/r7")
    public String r7(Model model) {
        List<EjecucionVista> filas;
        try {
            filas = resultados.ejecuciones().stream()
                    .map(e -> new EjecucionVista(e.executionId, e.implementation, e.state, e.startedAt,
                            e.finishedAt.isEmpty() ? null : e.finishedAt, e.readings < 0 ? null : e.readings))
                    .toList();
        } catch (ResultadosR7.NoDisponible e) {
            filas = List.of();
            model.addAttribute("aviso", e.getMessage());
        }
        model.addAttribute("ejecuciones", filas);
        return "r7";
    }
}
