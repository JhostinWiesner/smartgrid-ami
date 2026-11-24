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
        YearMonth mes = YearMonth.from(l.timestamp().atZone(ZoneOffset.UTC));
        Celda c = celdas.computeIfAbsent(l.dispositivoId(), k -> new HashMap<>())
                .computeIfAbsent(mes, k -> new Celda(l.transformadorId()));
        c.sumaW += l.potenciaActivaKw().multiply(MIL).setScale(0, RoundingMode.HALF_UP).longValueExact();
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
