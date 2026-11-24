package co.edu.smartgrid.comun.energia;

import co.edu.smartgrid.comun.csv.Csv;
import co.edu.smartgrid.comun.tiempo.Tiempo;
import org.apache.commons.csv.CSVRecord;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Lee CSV de telemetría (meter_id, transformer_id, timestamp, voltaje_rms, potencia_activa_kw,
 * energia_acumulada_kwh, codigo_evento). {@link #leer(Path)} carga todo en memoria: solo para muestras.
 * Para archivos grandes usar {@link #recorrer(Path, Consumer)} (streaming) con un {@link AcumuladorPotencia}.
 */
public final class LectorLecturas {

    private LectorLecturas() { }

    public static List<Lectura> leer(Path archivo) {
        List<Lectura> out = new ArrayList<>();
        recorrer(archivo, out::add);
        return out;
    }

    public static void recorrer(Path archivo, Consumer<Lectura> consumidor) {
        Csv.recorrer(archivo, r -> consumidor.accept(aLectura(r)));
    }

    private static Lectura aLectura(CSVRecord r) {
        return new Lectura(r.get("meter_id"), r.get("transformer_id"), Tiempo.parsear(r.get("timestamp")),
                new BigDecimal(r.get("potencia_activa_kw")), new BigDecimal(r.get("energia_acumulada_kwh")));
    }
}
