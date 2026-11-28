package co.edu.smartgrid.cliente;

import co.edu.smartgrid.comun.topologia.Topologia;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Aciertos por zona de E3: 100 % de la zona notificada, 0 de otras zonas, y los cambios que no llegaron a nadie. */
class ResumenTest {

    private MapaOperadores mapa;
    @TempDir
    Path tmp;

    @BeforeEach
    void preparar() {
        mapa = new MapaOperadores(Topologia.cargar(Path.of(System.getProperty("data.dir", "data"))), 30);
    }

    private static String fila(MapaOperadores.Operador op, String trafo, String causa, long latenciaMs, boolean pertenece) {
        return String.join(",", op.operadorId(), "\"" + op.zona() + "\"", op.circuitoId(), "TRANSFORMADOR", trafo, "CORTE",
                causa, "2025-01-01T00:00:00Z", "2025-01-01T00:00:01Z", Long.toString(latenciaMs), Boolean.toString(pertenece));
    }

    private Path csv(List<String> filas) throws IOException {
        List<String> l = new ArrayList<>();
        l.add(RegistroRecepciones.ENCABEZADO);
        l.addAll(filas);
        Path p = tmp.resolve("recepciones.csv");
        Files.write(p, l);
        return p;
    }

    @Test
    void todosLosOperadoresDeLaZonaYNingunOtroDanCienPorCientoYCeroDeOtrasZonas() throws Exception {
        List<String> filas = new ArrayList<>();
        long ms = 100;
        for (var op : mapa.operadoresDe("MT-01")) {
            filas.add(fila(op, "T-101", "c1", ms += 100, true));
        }
        Resumen.Resultado r = Resumen.calcular(csv(filas), null, mapa);
        assertThat(r.porcentajeZonaNotificada()).isEqualTo(100.0);
        assertThat(r.recibidosEnOtrasZonas()).isZero();
        assertThat(r.cambiosNoRecibidos()).isZero();
        assertThat(r.latenciaMaxMs()).isEqualTo(100L + 100L * mapa.operadoresDe("MT-01").size());
    }

    @Test
    void unOperadorDeLaZonaQueNoRecibioBajaElPorcentaje() throws Exception {
        var ops = mapa.operadoresDe("MT-01");
        List<String> filas = new ArrayList<>();
        for (var op : ops.subList(0, ops.size() - 1)) {
            filas.add(fila(op, "T-101", "c1", 10, true));
        }
        Resumen.Resultado r = Resumen.calcular(csv(filas), null, mapa);
        assertThat(r.recibidosEnZona()).isEqualTo(ops.size() - 1);
        assertThat(r.esperadosEnZona()).isEqualTo(ops.size());
        assertThat(r.porcentajeZonaNotificada()).isLessThan(100.0);
    }

    @Test
    void laRecepcionDeUnOperadorDeOtraZonaSeCuentaAparte() throws Exception {
        var otro = mapa.operadoresDe("MT-02").get(0);
        List<String> filas = new ArrayList<>();
        mapa.operadoresDe("MT-01").forEach(op -> filas.add(fila(op, "T-101", "c1", 10, true)));
        filas.add(fila(otro, "T-101", "c1", 10, false));   // T-101 es de MT-01 y le llegó a un operador de MT-02
        Resumen.Resultado r = Resumen.calcular(csv(filas), null, mapa);
        assertThat(r.recibidosEnOtrasZonas()).isEqualTo(1);
        assertThat(r.porcentajeZonaNotificada()).isEqualTo(100.0);
    }

    @Test
    void unCambioEsperadoQueNoLlegoANadieSeCuenta() throws Exception {
        Path esperados = tmp.resolve("esperados.csv");
        Files.write(esperados, List.of("causa_id,tipo_elemento,elemento", "c9,TRANSFORMADOR,T-201"));
        List<String> filas = new ArrayList<>();
        mapa.operadoresDe("MT-01").forEach(op -> filas.add(fila(op, "T-101", "c1", 10, true)));
        Resumen.Resultado r = Resumen.calcular(csv(filas), esperados, mapa);
        assertThat(r.cambiosNoRecibidos()).isEqualTo(1);
        assertThat(r.porcentajeZonaNotificada()).isLessThan(100.0);
        assertThat(r.porZona()).hasSize(2);
    }

    @Test
    void lasCeldasConComasEntreComillasSeParten() {
        assertThat(Resumen.partir("a,\"b,c\",d,\"e\"\"f\"")).containsExactly("a", "b,c", "d", "e\"f");
    }
}
