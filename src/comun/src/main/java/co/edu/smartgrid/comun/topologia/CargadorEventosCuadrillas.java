package co.edu.smartgrid.comun.topologia;

import co.edu.smartgrid.comun.csv.Csv;
import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.comun.estado.EventoCampo;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.comun.tiempo.Tiempo;
import org.apache.commons.csv.CSVRecord;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * Carga eventos_cuadrillas.csv como reportes de campo. Normaliza "MACRO-T&lt;n&gt;" a "MACRO-T-&lt;n&gt;" con una
 * advertencia (docs/calidad-datos.md); el CSV no se modifica. {@code estado_atencion} no se usa.
 * La normalización es solo de este cargador: la ingesta valida los ids tal cual.
 */
public final class CargadorEventosCuadrillas {

    private static final Logger LOG = Logger.getLogger(CargadorEventosCuadrillas.class.getName());
    private static final Pattern MACRO_SIN_GUION = Pattern.compile("^MACRO-T(\\d+)$");

    private CargadorEventosCuadrillas() { }

    public static List<ReporteCampo> cargar(Path archivo, CatalogoEventosCampo catalogo) {
        List<ReporteCampo> out = new ArrayList<>();
        for (CSVRecord r : Csv.leer(archivo)) {
            String referencia = r.get("id_reporte");
            String texto = r.get("tipo_evento");
            EventoCampo evento = catalogo.buscarPorTextoDataset(texto).orElseThrow(() ->
                    new IllegalArgumentException("Tipo de evento fuera del catálogo (" + referencia + "): " + texto));
            Instant ocurrido = Tiempo.parsear(r.get("fecha_hora"));
            String medidor = r.get("meter_id");
            out.add(new ReporteCampo(
                    UUID.nameUUIDFromBytes(("reporte:" + referencia).getBytes(StandardCharsets.UTF_8)),
                    r.get("tecnico_id"),
                    r.get("transformer_id"),
                    medidor.isBlank() ? null : normalizarDispositivo(medidor),
                    evento.codigo(),
                    ocurrido,
                    ocurrido,
                    referencia));
        }
        return out;
    }

    /** MACRO-T101 → MACRO-T-101 (con advertencia). Cualquier otro id queda igual. */
    public static String normalizarDispositivo(String id) {
        var m = MACRO_SIN_GUION.matcher(id);
        if (m.matches()) {
            String normalizado = "MACRO-T-" + m.group(1);
            LOG.warning("Id de macromedidor normalizado: " + id + " -> " + normalizado);
            return normalizado;
        }
        return id;
    }
}
