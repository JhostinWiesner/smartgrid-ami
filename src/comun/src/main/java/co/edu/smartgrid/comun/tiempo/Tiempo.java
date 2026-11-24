package co.edu.smartgrid.comun.tiempo;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/** Conversión de tiempos (ADR 0005): todo se interpreta y guarda en UTC. */
public final class Tiempo {

    /** Formato del dataset y de R12: YYYY-MM-DD HH24:MI:SS, sin zona. */
    private static final DateTimeFormatter DATASET = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private Tiempo() { }

    /** Acepta "2025-01-01 00:00:00" (sin zona, se toma como UTC) o ISO-8601 con zona ("...Z"). */
    public static Instant parsear(String texto) {
        String t = texto.trim();
        if (t.indexOf('T') >= 0) {
            return Instant.parse(t);
        }
        return LocalDateTime.parse(t, DATASET).toInstant(ZoneOffset.UTC);
    }
}
