package co.edu.smartgrid.monolito.consola;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Consola del COD (R4): mapa Leaflet con el estado de los transformadores, que consulta {@code /api/v1/estado} cada
 * segundo (polling, ADR 0009). La sesión determina qué circuitos se ven.
 */
@Controller
public class ConsolaController {

    private final String tilesUrl;
    private final String tilesAtribucion;
    private final long pollingMs;

    public ConsolaController(
            @Value("${smartgrid.consola.tiles-url}") String tilesUrl,
            @Value("${smartgrid.consola.tiles-atribucion}") String tilesAtribucion,
            @Value("${smartgrid.consola.polling-ms}") long pollingMs) {
        this.tilesUrl = tilesUrl;
        this.tilesAtribucion = tilesAtribucion;
        this.pollingMs = pollingMs;
    }

    @GetMapping("/consola")
    public String consola(Authentication autenticado, Model model) {
        model.addAttribute("alcance", EstadoController.esAdministrador(autenticado) ? "Toda la red" : "Mis circuitos");
        model.addAttribute("tilesUrl", tilesUrl);
        model.addAttribute("tilesAtribucion", tilesAtribucion);
        model.addAttribute("pollingMs", pollingMs);
        return "consola";
    }
}
