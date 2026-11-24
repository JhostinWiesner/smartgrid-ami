package co.edu.smartgrid.comun.csv;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Utilidades de lectura de CSV con encabezado (UTF-8, tolera BOM). */
public final class Csv {

    private static final CSVFormat FORMATO = CSVFormat.DEFAULT.builder()
            .setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).setTrim(true).build();

    private Csv() { }

    /** Lee todo el archivo en memoria: solo para archivos pequeños (nunca la telemetría completa). */
    public static List<CSVRecord> leer(Path archivo) {
        List<CSVRecord> out = new ArrayList<>();
        recorrer(archivo, out::add);
        return out;
    }

    /** Recorre el archivo registro a registro, sin cargarlo completo. */
    public static void recorrer(Path archivo, Consumer<CSVRecord> consumidor) {
        try (Reader r = Files.newBufferedReader(archivo, StandardCharsets.UTF_8)) {
            recorrer(r, consumidor);
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo leer " + archivo, e);
        }
    }

    public static List<CSVRecord> leerRecurso(String recurso) {
        try (InputStream in = Csv.class.getResourceAsStream(recurso)) {
            if (in == null) {
                throw new IllegalArgumentException("Recurso no encontrado: " + recurso);
            }
            List<CSVRecord> out = new ArrayList<>();
            recorrer(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)), out::add);
            return out;
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo leer " + recurso, e);
        }
    }

    private static void recorrer(Reader reader, Consumer<CSVRecord> consumidor) {
        try {
            Reader r = quitarBom(reader);
            try (CSVParser p = FORMATO.parse(r)) {
                for (CSVRecord rec : p) {
                    consumidor.accept(rec);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Reader quitarBom(Reader reader) throws IOException {
        BufferedReader br = reader instanceof BufferedReader b ? b : new BufferedReader(reader);
        br.mark(1);
        int c = br.read();
        if (c != '﻿') {
            br.reset();
        }
        return br;
    }
}
