package co.edu.smartgrid.comun.estado;

import co.edu.smartgrid.comun.csv.Csv;
import co.edu.smartgrid.comun.modelo.EstadoOperativo;
import co.edu.smartgrid.comun.modelo.Retencion;
import org.apache.commons.csv.CSVRecord;

import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** Catálogo cerrado de eventos de campo, cargado de {@code eventos-campo.csv} (ADR 0008). */
public final class CatalogoEventosCampo {

    private static final String RECURSO = "/config/eventos-campo.csv";

    private final Map<String, EventoCampo> porCodigo;
    private final Map<String, EventoCampo> porTextoDataset;

    private CatalogoEventosCampo(List<EventoCampo> eventos) {
        Map<String, EventoCampo> codigos = new LinkedHashMap<>();
        Map<String, EventoCampo> textos = new LinkedHashMap<>();
        for (EventoCampo e : eventos) {
            codigos.put(e.codigo(), e);
            if (!e.textoDataset().isBlank()) {
                textos.put(clave(e.textoDataset()), e);
            }
        }
        this.porCodigo = Collections.unmodifiableMap(codigos);
        this.porTextoDataset = Collections.unmodifiableMap(textos);
    }

    public static CatalogoEventosCampo porDefecto() {
        return desde(Csv.leerRecurso(RECURSO));
    }

    public static CatalogoEventosCampo cargar(Path archivo) {
        return desde(Csv.leer(archivo));
    }

    private static CatalogoEventosCampo desde(List<CSVRecord> filas) {
        return new CatalogoEventosCampo(filas.stream().map(r -> {
            EstadoOperativo estado = EstadoOperativo.valueOf(r.get("estado"));
            // retención explícita o la que corresponde al estado (ADR 0008)
            Retencion retencion = r.isMapped("retencion") && r.isSet("retencion") && !r.get("retencion").isBlank()
                    ? Retencion.valueOf(r.get("retencion"))
                    : Retencion.deEstado(estado).orElse(Retencion.TRANSITORIO);
            return new EventoCampo(r.get("codigo"), r.get("texto"), r.get("categoria"), r.get("prioridad"), estado,
                    retencion, r.get("texto_dataset"));
        }).toList());
    }

    public Collection<String> codigos() {
        return porCodigo.keySet();
    }

    public Optional<EventoCampo> buscar(String codigo) {
        return Optional.ofNullable(porCodigo.get(codigo));
    }

    /** Busca por el texto original de eventos_cuadrillas.csv (sin distinguir mayúsculas). */
    public Optional<EventoCampo> buscarPorTextoDataset(String texto) {
        return Optional.ofNullable(porTextoDataset.get(clave(texto)));
    }

    private static String clave(String texto) {
        return texto.trim().toLowerCase(Locale.ROOT);
    }
}
