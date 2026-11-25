package co.edu.smartgrid.comun.energia;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;

/**
 * Acumula la potencia activa por dispositivo y mes UTC en vatios enteros (potencia × 1000, redondeada),
 * sin error de coma flotante (ADR 0006). Se alimenta lectura a lectura, así que sirve para procesar la
 * telemetría completa en streaming. No es seguro entre hilos.
 */
public final class AcumuladorPotencia {

    private static final BigDecimal MIL = BigDecimal.valueOf(1000);

    private static final class Celda {
        final String transformadorId;
        long sumaW;
        int lecturas;

        Celda(String transformadorId) {
            this.transformadorId = transformadorId;
        }
    }

    private final Map<String, Map<YearMonth, Celda>> celdas = new HashMap<>();

    public void agregar(Lectura l) {
        agregar(l.dispositivoId(), l.transformadorId(), YearMonth.from(l.timestamp().atZone(ZoneOffset.UTC)),
                l.potenciaActivaKw().multiply(MIL).setScale(0, RoundingMode.HALF_UP).longValueExact());
    }

    /**
     * Suma una lectura ya convertida a vatios enteros (ver {@link Potencia}) en el mes UTC indicado. Es la ruta de
     * recorridos de cientos de millones de filas (análisis anual): sin {@code BigDecimal} ni conversión de fechas.
     */
    public void agregar(String dispositivoId, String transformadorId, YearMonth mes, long potenciaW) {
        Celda c = celdas.computeIfAbsent(dispositivoId, k -> new HashMap<>())
                .computeIfAbsent(mes, k -> new Celda(transformadorId));
        c.sumaW += potenciaW;
        c.lecturas++;
    }

    /** @return dispositivo → (mes → suma de potencia); copia inmutable del estado actual */
    public Map<String, Map<YearMonth, PotenciaMensual>> resultado() {
        Map<String, Map<YearMonth, PotenciaMensual>> out = new HashMap<>();
        celdas.forEach((id, porMes) -> {
            Map<YearMonth, PotenciaMensual> m = new HashMap<>();
            porMes.forEach((mes, c) -> m.put(mes, new PotenciaMensual(id, c.transformadorId, mes, c.sumaW,
                    c.lecturas)));
            out.put(id, Map.copyOf(m));
        });
        return Map.copyOf(out);
    }
}
