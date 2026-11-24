package co.edu.smartgrid.comun.energia;

import co.edu.smartgrid.comun.csv.Csv;
import org.apache.commons.csv.CSVRecord;

import java.nio.file.Path;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.Map;

/** Lee muestras/potencia_mensual.csv: meter_id, transformer_id, mes (yyyy-MM), suma_potencia_w, lecturas. */
public final class LectorPotenciaMensual {

    private LectorPotenciaMensual() { }

    /** @return dispositivo → (mes → suma de potencia) */
    public static Map<String, Map<YearMonth, PotenciaMensual>> leer(Path archivo) {
        Map<String, Map<YearMonth, PotenciaMensual>> out = new HashMap<>();
        for (CSVRecord r : Csv.leer(archivo)) {
            YearMonth mes = YearMonth.parse(r.get("mes"));
            PotenciaMensual p = new PotenciaMensual(r.get("meter_id"), r.get("transformer_id"), mes,
                    Long.parseLong(r.get("suma_potencia_w")), Integer.parseInt(r.get("lecturas")));
            out.computeIfAbsent(p.dispositivoId(), k -> new HashMap<>()).put(mes, p);
        }
        return out;
    }
}
