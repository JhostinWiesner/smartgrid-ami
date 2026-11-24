package co.edu.smartgrid.simulador.transporte;

import co.edu.smartgrid.comun.modelo.LoteDatagramas;
import co.edu.smartgrid.comun.modelo.ReporteCampo;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Escribe cada lote y cada reporte como una línea JSON (lotes.jsonl, reportes.jsonl) para probar sin backend. */
public final class TransporteArchivo extends TransporteLocal {

    private final BufferedWriter lotes;
    private final BufferedWriter reportes;

    public TransporteArchivo(Path directorio) {
        try {
            Files.createDirectories(directorio);
            this.lotes = Files.newBufferedWriter(directorio.resolve("lotes.jsonl"), StandardCharsets.UTF_8);
            this.reportes = Files.newBufferedWriter(directorio.resolve("reportes.jsonl"), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    protected void escribirLote(LoteDatagramas lote) throws IOException {
        lotes.write(Json.mapper().writeValueAsString(lote));
        lotes.newLine();
    }

    @Override
    protected void escribirReporte(ReporteCampo reporte) throws IOException {
        reportes.write(Json.mapper().writeValueAsString(reporte));
        reportes.newLine();
    }

    @Override
    public synchronized void close() {
        try {
            lotes.close();
            reportes.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
