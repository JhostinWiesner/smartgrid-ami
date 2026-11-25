package co.edu.smartgrid.monolito.analitica;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/** Vista de R7 en la consola: lanzar el análisis y ver balance y críticos de cada ejecución. */
@Controller
public class ConsolaR7Controller {

    private final AnalisisRepository repo;

    public ConsolaR7Controller(AnalisisRepository repo) {
        this.repo = repo;
    }

    @GetMapping("/consola/r7")
    public String r7(Model model) {
        model.addAttribute("ejecuciones", repo.listar());
        return "r7";
    }
}
