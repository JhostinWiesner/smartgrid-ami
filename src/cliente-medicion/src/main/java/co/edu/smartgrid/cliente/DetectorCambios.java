package co.edu.smartgrid.cliente;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Detecta los cambios de estado en las vistas que recibe un operador. La primera vista es la línea base (el estado que
 * ya existía al conectarse, no se cuenta); desde la segunda, un elemento con un {@code causaId} distinto del anterior es un
 * cambio nuevo, con el {@code causaEmitidoEn} del datagrama (o reporte) que lo causó.
 *
 * <p>Con polling puede perderse un cambio intermedio si el mismo elemento cambia dos veces entre dos consultas; con SSE no.
 */
public final class DetectorCambios {

    /** Un cambio recibido por el operador. */
    public record Cambio(String tipoElemento, String elemento, String estado, String causaId, Instant emitidoEn) { }

    private final Map<String, String> causaVista = new HashMap<>();
    private boolean lineaBase = true;

    /** @param vista JSON de {@code VistaEstado} ({@code circuitos[].transformadores[]}) */
    public synchronized List<Cambio> procesar(JsonNode vista) {
        List<Cambio> cambios = new ArrayList<>();
        for (JsonNode c : vista.path("circuitos")) {
            revisar("CIRCUITO", c, cambios);
            for (JsonNode t : c.path("transformadores")) {
                revisar("TRANSFORMADOR", t, cambios);
            }
        }
        lineaBase = false;
        return cambios;
    }

    private void revisar(String tipo, JsonNode e, List<Cambio> cambios) {
        JsonNode causa = e.path("causaId");
        if (causa.isMissingNode() || causa.isNull() || causa.asText().isEmpty()) {
            return;
        }
        String clave = tipo + ":" + e.path("id").asText();
        String anterior = causaVista.put(clave, causa.asText());
        if (lineaBase || causa.asText().equals(anterior)) {
            return;
        }
        JsonNode emitido = e.path("causaEmitidoEn");
        cambios.add(new Cambio(tipo, e.path("id").asText(), e.path("estado").asText(), causa.asText(),
                emitido.isNull() || emitido.isMissingNode() ? null : Instant.parse(emitido.asText())));
    }

    public synchronized boolean tieneLineaBase() {
        return !lineaBase;
    }
}
