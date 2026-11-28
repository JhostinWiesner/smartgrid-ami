package co.edu.smartgrid.monolito;

import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.LoteDatagramas;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.comun.modelo.RespuestaLote;
import co.edu.smartgrid.comun.modelo.RespuestaReporte;
import co.edu.smartgrid.comun.topologia.Topologia;
import co.edu.smartgrid.monolito.recepcion.ice.ServidorIce;
import co.edu.smartgrid.simulador.Opciones;
import co.edu.smartgrid.simulador.Simulador;
import co.edu.smartgrid.simulador.borde.AlmacenOutbox;
import co.edu.smartgrid.simulador.registro.RegistroEmitidos;
import co.edu.smartgrid.simulador.transporte.Transporte;
import co.edu.smartgrid.simulador.transporte.TransporteException;
import co.edu.smartgrid.simulador.transporte.TransporteHttp;
import co.edu.smartgrid.simulador.transporte.TransporteIce;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Recepción por ZeroC Ice del monolito: el simulador envía con {@link TransporteIce} al servant real (con PostgreSQL) y
 * el resultado es el mismo que por HTTP (misma condición de transporte que el distribuido, ADR 0009 y 0017).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"smartgrid.ice.habilitado=true", "smartgrid.ice.endpoints=tcp -h 127.0.0.1 -p 0"})
class RecepcionIceTest extends PruebaConBd {

    private static final Instant T0 = Instant.parse("2025-01-01T00:00:00Z");

    @LocalServerPort
    int puerto;
    @Autowired
    ServidorIce servidor;
    @Autowired
    Topologia topologia;
    @Value("${smartgrid.data-dir}")
    Path dataDir;
    @TempDir
    Path tmp;

    @BeforeEach
    void limpiar() {
        limpiarOperacion();
    }

    private TransporteIce ice() {
        return new TransporteIce("TelemetryIngestor:" + servidor.endpointEfectivo());
    }

    private static Datagrama dg(String dispositivo, String transformador, int seg) {
        Instant ts = T0.plusSeconds(seg);
        return new Datagrama(UUID.randomUUID(), dispositivo, transformador, ts, new BigDecimal("120.0"),
                new BigDecimal("0.500"), new BigDecimal("1000.000"), "NORMAL", ts);
    }

    @Test
    void loteNuevoDuplicadoYRechazadoSePersistenYSeResponden() throws Exception {
        Datagrama a = dg("SM-0001", "T-101", 0);
        Datagrama b = dg("SM-0002", "T-101", 0);
        Datagrama desconocido = dg("SM-9999", "T-101", 0);
        try (TransporteIce transporte = ice()) {
            // lote nuevo con un rechazado (medidor desconocido)
            RespuestaLote r1 = transporte.enviarLote(new LoteDatagramas(UUID.randomUUID(), T0, List.of(a, b, desconocido)));
            assertThat(r1.aceptados()).containsExactlyInAnyOrder(a.id(), b.id());
            assertThat(r1.duplicados()).isEmpty();
            assertThat(r1.rechazados()).extracting(RespuestaLote.Rechazo::id).containsExactly(desconocido.id());
            assertThat(contar("operacion.lectura")).isEqualTo(2);

            // el mismo lote otra vez: duplicados, y nada nuevo en la base
            RespuestaLote r2 = transporte.enviarLote(new LoteDatagramas(UUID.randomUUID(), T0, List.of(a, b)));
            assertThat(r2.aceptados()).isEmpty();
            assertThat(r2.duplicados()).containsExactlyInAnyOrder(a.id(), b.id());
            assertThat(contar("operacion.lectura")).isEqualTo(2);
        }
    }

    @Test
    void unLoteMayorQueElMaximoEsUnRechazoPermanente() throws Exception {
        List<Datagrama> mucho = new ArrayList<>();
        for (int i = 0; i < LoteDatagramas.TAMANO_MAXIMO + 1; i++) {
            mucho.add(dg("SM-0001", "T-101", i));
        }
        try (TransporteIce transporte = ice()) {
            assertThatThrownBy(() -> transporte.enviarLote(new LoteDatagramas(UUID.randomUUID(), T0, mucho)))
                    .isInstanceOfSatisfying(TransporteException.class, e -> assertThat(e.permanente()).isTrue());
        }
        assertThat(contar("operacion.lectura")).isZero();
    }

    @Test
    void elReporteDeCampoSeAceptaSeDuplicaYSeRechaza() throws Exception {
        ReporteCampo reporte = new ReporteCampo(UUID.randomUUID(), "CUAD-01", "T-101", "SM-0002",
                "FUSIBLE_PRIMARIO_FUNDIDO", T0, T0, "REP-1");
        ReporteCampo fueraDeCatalogo = new ReporteCampo(UUID.randomUUID(), "CUAD-01", "T-101", null,
                "NO_EXISTE", T0, T0, null);
        try (TransporteIce transporte = ice()) {
            assertThat(transporte.enviarReporte(reporte).resultado()).isEqualTo("ACEPTADO");
            assertThat(transporte.enviarReporte(reporte).resultado()).isEqualTo("DUPLICADO");
            RespuestaReporte rechazado = transporte.enviarReporte(fueraDeCatalogo);
            assertThat(rechazado.resultado()).isEqualTo("RECHAZADO");
            assertThat(rechazado.motivo()).isNotBlank();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM operacion.evento WHERE origen = 'REPORTE_CAMPO'", Long.class))
                .isEqualTo(1);
    }

    /** Corre el simulador (escenario corto con eventos, k=2) con el transporte dado y devuelve las filas del registro. */
    private List<String> correr(Transporte transporte, Path salida) throws Exception {
        Opciones o = Opciones.desdeArgs("--velocidad=0", "--espera-final=30", "--outbox=memoria", "--data=" + dataDir,
                "--salida=" + salida, "--corrida=comparacion", "--semilla=7", "--inicio=2025-01-01T00:00:00Z",
                "--duracion=120", "--k=2", "--evento=LAST_GASP@30:T-201+60",
                "--evento=REPORTE@30:FUSIBLE_PRIMARIO_FUNDIDO:T-101:SM-0002:CUAD-01", "--reintento-inicial-ms=20");
        try (RegistroEmitidos registro = new RegistroEmitidos(o.archivoRegistro(), false)) {
            new Simulador(o, topologia, CatalogoEventosCampo.porDefecto(), transporte, AlmacenOutbox.enMemoria(), registro,
                    Clock.systemUTC()).ejecutar();
        }
        List<String> lineas = Files.readAllLines(o.archivoRegistro());
        List<String> filas = new ArrayList<>();
        for (String linea : lineas.subList(1, lineas.size())) {
            String[] f = linea.split(",");
            // id, dispositivo, codigo y resultado: emitidoEn, confirmadoEn e intentos dependen del reloj real
            filas.add(f[0] + "," + f[1] + "," + f[2] + "," + f[6]);
        }
        Collections.sort(filas);
        return filas;
    }

    @Test
    void elRegistroDeEmitidosEsIgualPorHttpYPorIce() throws Exception {
        List<String> porHttp;
        try (TransporteHttp http = new TransporteHttp("http://localhost:" + puerto)) {
            porHttp = correr(http, Files.createDirectories(tmp.resolve("http")));
        }
        long lecturasHttp = contar("operacion.lectura");
        limpiarOperacion();
        List<String> porIce;
        try (TransporteIce transporte = ice()) {
            porIce = correr(transporte, Files.createDirectories(tmp.resolve("ice")));
        }

        assertThat(porHttp).isNotEmpty();
        assertThat(porIce).isEqualTo(porHttp);
        assertThat(porIce).allMatch(f -> f.endsWith(",ACEPTADO"));
        assertThat(contar("operacion.lectura")).isEqualTo(lecturasHttp);
    }
}
