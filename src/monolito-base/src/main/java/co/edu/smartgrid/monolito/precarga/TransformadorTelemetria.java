package co.edu.smartgrid.monolito.precarga;

import co.edu.smartgrid.comun.energia.Potencia;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Convierte en streaming el CSV de telemetría al formato de {@code analitica.lectura_historica} para {@code COPY}:
 * {@code meter_id,transformer_id,timestamp,voltaje_rms,potencia_activa_kw,energia_acumulada_kwh,codigo_evento} →
 * {@code dispositivo,transformador,ts,voltaje,potencia_w,energia,codigo}, con la potencia en vatios enteros exactos
 * ({@link Potencia#vatios}). Nunca carga el archivo en memoria: lee línea a línea y entrega bytes bajo demanda.
 *
 * <p>Entrega como máximo {@code filasPorBloque} filas por bloque (luego devuelve fin de datos, y {@link #hayMas()}
 * dice si queda más): cada bloque es un {@code COPY} y una transacción.
 */
public final class TransformadorTelemetria extends InputStream {

    public static final String ENCABEZADO =
            "meter_id,transformer_id,timestamp,voltaje_rms,potencia_activa_kw,energia_acumulada_kwh,codigo_evento";

    private static final int UMBRAL_BUFFER = 256 * 1024;

    private final BufferedReader lector;
    private final long filasPorBloque;
    private byte[] buffer = new byte[UMBRAL_BUFFER + 4096];
    private int posicion;
    private int limite;
    private long filasDelBloque;
    private long filasTotales;
    private long numeroDeLinea = 1;           // el encabezado es la línea 1
    private boolean agotado;
    private final StringBuilder fila = new StringBuilder(128);

    /** Lee y valida el encabezado. */
    public TransformadorTelemetria(BufferedReader lector, long filasPorBloque) throws IOException {
        this.lector = lector;
        this.filasPorBloque = filasPorBloque;
        String encabezado = lector.readLine();
        if (encabezado == null || !encabezado.strip().replace("﻿", "").equals(ENCABEZADO)) {
            throw new IllegalArgumentException("Encabezado inesperado en la línea 1: se esperaba '" + ENCABEZADO
                    + "' y llegó '" + encabezado + "'");
        }
    }

    /** ¿Quedan filas por leer del archivo (después del bloque actual)? */
    public boolean hayMas() throws IOException {
        if (posicion < limite) {
            return true;
        }
        if (filasDelBloque >= filasPorBloque) {
            return true;      // el bloque se cortó por tamaño: no se sabe si hay más hasta intentar el siguiente
        }
        return !agotado;
    }

    /** Empieza un bloque nuevo (después de que el {@code COPY} anterior consumió hasta el fin de datos). */
    public void siguienteBloque() {
        filasDelBloque = 0;
    }

    public long filasTotales() {
        return filasTotales;
    }

    public long filasDelBloque() {
        return filasDelBloque;
    }

    @Override
    public int read() throws IOException {
        byte[] uno = new byte[1];
        int n = read(uno, 0, 1);
        return n < 0 ? -1 : uno[0] & 0xFF;
    }

    @Override
    public int read(byte[] destino, int desde, int largo) throws IOException {
        if (posicion >= limite) {
            if (!rellenar()) {
                return -1;
            }
        }
        int n = Math.min(largo, limite - posicion);
        System.arraycopy(buffer, posicion, destino, desde, n);
        posicion += n;
        return n;
    }

    /** Transforma líneas hasta llenar el buffer o terminar el bloque. @return false si no hay nada más en este bloque */
    private boolean rellenar() throws IOException {
        posicion = 0;
        limite = 0;
        while (limite < UMBRAL_BUFFER && filasDelBloque < filasPorBloque && !agotado) {
            String linea = lector.readLine();
            if (linea == null) {
                agotado = true;
                break;
            }
            numeroDeLinea++;
            if (linea.isEmpty()) {
                continue;
            }
            transformar(linea);
        }
        return limite > 0;
    }

    private void transformar(String linea) {
        int[] comas = new int[6];
        int encontradas = 0;
        for (int i = 0; i < linea.length() && encontradas < 7; i++) {
            if (linea.charAt(i) == ',') {
                if (encontradas == 6) {
                    encontradas = 7;
                    break;
                }
                comas[encontradas++] = i;
            }
        }
        if (encontradas != 6) {
            throw new IllegalArgumentException("Línea " + numeroDeLinea + ": se esperaban 7 columnas: " + linea);
        }
        long vatios;
        try {
            vatios = Potencia.vatios(linea.substring(comas[3] + 1, comas[4]));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Línea " + numeroDeLinea + ": potencia no válida: " + linea, e);
        }
        if (vatios > Integer.MAX_VALUE || vatios < Integer.MIN_VALUE) {
            throw new IllegalArgumentException("Línea " + numeroDeLinea + ": potencia fuera del rango de integer: " + linea);
        }
        fila.setLength(0);
        fila.append(linea, 0, comas[3] + 1)               // meter_id, transformer_id, timestamp, voltaje_rms,
                .append(vatios).append(',')
                .append(linea, comas[4] + 1, linea.length()).append('\n');
        byte[] bytes = fila.toString().getBytes(StandardCharsets.UTF_8);
        if (limite + bytes.length > buffer.length) {
            buffer = Arrays.copyOf(buffer, Math.max(buffer.length * 2, limite + bytes.length));
        }
        System.arraycopy(bytes, 0, buffer, limite, bytes.length);
        limite += bytes.length;
        filasDelBloque++;
        filasTotales++;
    }

    @Override
    public void close() throws IOException {
        lector.close();
    }
}
