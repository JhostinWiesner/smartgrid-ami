package co.edu.smartgrid.simulador.generacion;

import java.nio.charset.StandardCharsets;
import java.util.SplittableRandom;
import java.util.UUID;

/**
 * Identificadores deterministas, derivados de semilla + corrida + dispositivo + tick. Con la misma corrida (un
 * reinicio sobre la misma salida), regenerar un tick produce los mismos ids, que la ingesta trata como duplicados
 * (idempotencia). Con otra corrida los ids cambian: dos experimentos con la misma semilla no chocan.
 */
public final class Ids {

    private Ids() { }

    public static UUID datagrama(long semilla, String corrida, String dispositivoId, long tick) {
        return uuid("dgm:" + semilla + ":" + corrida + ":" + dispositivoId + ":" + tick);
    }

    public static UUID lote(long semilla, String corrida, String transformadorId, long tick, int fragmento) {
        return uuid("lote:" + semilla + ":" + corrida + ":" + transformadorId + ":" + tick + ":" + fragmento);
    }

    public static UUID reporte(long semilla, String corrida, String clave) {
        return uuid("rep:" + semilla + ":" + corrida + ":" + clave);
    }

    public static UUID uuid(String clave) {
        return UUID.nameUUIDFromBytes(clave.getBytes(StandardCharsets.UTF_8));
    }

    /** Generador independiente por dispositivo: el resultado no depende del orden ni de los hilos. */
    public static SplittableRandom aleatorio(long semilla, String dispositivoId) {
        return new SplittableRandom(semilla * 0x9E3779B97F4A7C15L + dispositivoId.hashCode());
    }
}
