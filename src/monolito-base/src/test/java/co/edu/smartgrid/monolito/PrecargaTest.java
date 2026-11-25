package co.edu.smartgrid.monolito;

import co.edu.smartgrid.comun.energia.Potencia;
import co.edu.smartgrid.monolito.precarga.CargaMasiva;
import co.edu.smartgrid.monolito.precarga.TransformadorTelemetria;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.BufferedReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Precarga con COPY: se prueba con data/muestras (nunca con el archivo de 47 GB). */
class PrecargaTest extends PruebaConBd {

    private static final Path MUESTRA = Path.of(System.getProperty("smartgrid.data-dir"), "muestras/lecturas_inicio_mes.csv");

    @Autowired
    CargaMasiva carga;
    @TempDir
    Path tmp;

    @BeforeEach
    @AfterEach
    void limpiar() {
        limpiarHistorica();
    }

    private static String transformar(String csv) throws Exception {
        try (var t = new TransformadorTelemetria(new BufferedReader(new StringReader(csv)), 100)) {
            return new String(t.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void laTransformacionConvierteKwAVatiosEnterosYConservaElResto() throws Exception {
        String csv = TransformadorTelemetria.ENCABEZADO + "\n"
                + "SM-0001,T-101,2025-01-01 00:00:00,122.9,0.818,4411.12,NORMAL\n"
                + "MACRO-T-101,T-101,2025-01-01 00:00:30,119.8,19.242,373343.44,TAMPER_ALARM";   // sin salto final
        assertThat(transformar(csv)).isEqualTo("SM-0001,T-101,2025-01-01 00:00:00,122.9,818,4411.12,NORMAL\n"
                + "MACRO-T-101,T-101,2025-01-01 00:00:30,119.8,19242,373343.44,TAMPER_ALARM\n");
    }

    @Test
    void unEncabezadoOUnaLineaInvalidaFallanConElNumeroDeLinea() {
        assertThatThrownBy(() -> transformar("a,b,c\n")).hasMessageContaining("Encabezado");
        assertThatThrownBy(() -> transformar(TransformadorTelemetria.ENCABEZADO + "\nSM-1,T-1,2025-01-01 00:00:00,1,x,1,NORMAL\n"))
                .hasMessageContaining("Línea 2");
        assertThatThrownBy(() -> transformar(TransformadorTelemetria.ENCABEZADO + "\nSM-1,T-1,2025-01-01 00:00:00,1\n"))
                .hasMessageContaining("7 columnas");
    }

    @Test
    void cargaLaMuestraCompletaConLaPotenciaEnVatiosYLosTiemposEnUtc() throws Exception {
        CargaMasiva.Resultado r = carga.cargar(MUESTRA, 10_000_000, false);
        List<String> lineas = Files.readAllLines(MUESTRA);
        assertThat(r.filas()).isEqualTo(lineas.size() - 1).isEqualTo(9360);
        assertThat(r.bloques()).isEqualTo(1);
        assertThat(r.duracion()).isNotNull();
        assertThat(contar("analitica.lectura_historica")).isEqualTo(9360);

        long esperadoW = lineas.stream().skip(1).mapToLong(l -> Potencia.vatios(l.split(",")[4])).sum();
        assertThat(jdbc.queryForObject("SELECT sum(potencia_w) FROM analitica.lectura_historica", Long.class))
                .isEqualTo(esperadoW);
        var f = jdbc.queryForMap("SELECT potencia_w, voltaje_rms, energia_acumulada_kwh, codigo_evento, "
                + "extract(epoch FROM ts)::bigint AS epoch FROM analitica.lectura_historica "
                + "WHERE dispositivo_id = 'SM-0001' ORDER BY ts LIMIT 1");
        assertThat(f.get("potencia_w")).isEqualTo(818);
        assertThat(((Number) f.get("epoch")).longValue()).isEqualTo(1735689600L);    // 2025-01-01T00:00:00Z
        assertThat(jdbc.queryForObject("SELECT count(*) FROM analitica.lectura_historica WHERE codigo_evento = "
                + "'TAMPER_ALARM'", Long.class)).isEqualTo(15);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM analitica.lectura_historica_2025_12", Long.class))
                .isEqualTo(1440);                                                      // particiones mensuales
    }

    @Test
    void cargaPorBloquesSinPerderNiDuplicarFilas() throws Exception {
        CargaMasiva.Resultado r = carga.cargar(MUESTRA, 1000, false);
        assertThat(r.filas()).isEqualTo(9360);
        assertThat(r.bloques()).isEqualTo(10);
        assertThat(contar("analitica.lectura_historica")).isEqualTo(9360);
    }

    @Test
    void laPrecargaEsUnicaSalvoQueSeTrunque() throws Exception {
        carga.cargar(MUESTRA, 10_000_000, false);
        assertThatThrownBy(() -> carga.cargar(MUESTRA, 10_000_000, false)).hasMessageContaining("PRECARGA_TRUNCAR");
        assertThat(contar("analitica.lectura_historica")).isEqualTo(9360);
        carga.cargar(MUESTRA, 10_000_000, true);
        assertThat(contar("analitica.lectura_historica")).isEqualTo(9360);
    }

    @Test
    void unaFilaFueraDe2025HaceFallarElBloque() throws Exception {
        Path csv = tmp.resolve("fuera.csv");
        Files.writeString(csv, TransformadorTelemetria.ENCABEZADO + "\nSM-0001,T-101,2024-12-31 23:59:30,120,0.5,1,NORMAL\n");
        assertThatThrownBy(() -> carga.cargar(csv, 1000, false)).hasMessageContaining("COPY");
        assertThat(contar("analitica.lectura_historica")).isZero();
    }

    @Test
    void unArchivoInexistenteFalla() {
        assertThatThrownBy(() -> carga.cargar(tmp.resolve("no-existe.csv"), 1000, false))
                .hasMessageContaining("No se puede leer");
    }
}
