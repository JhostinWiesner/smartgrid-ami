package co.edu.smartgrid.monolito;

import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.comun.topologia.Topologia;
import co.edu.smartgrid.monolito.estado.CurrentStatusCache;
import co.edu.smartgrid.simulador.Opciones;
import co.edu.smartgrid.simulador.Simulador;
import co.edu.smartgrid.simulador.borde.AlmacenOutbox;
import co.edu.smartgrid.simulador.registro.RegistroEmitidos;
import co.edu.smartgrid.simulador.transporte.TransporteHttp;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Extremo a extremo: el simulador (transporte HTTP, escenario corto) contra el monolito real, sin pérdidas. La
 * conciliación se hace con el registro de emitidos del simulador y {@code operacion.lectura}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ExtremoAExtremoTest extends PruebaConBd {

    @LocalServerPort
    int puerto;
    @Autowired
    Topologia topologia;
    @Autowired
    CurrentStatusCache cache;
    @Value("${smartgrid.data-dir}")
    Path dataDir;
    @TempDir
    Path tmp;

    @BeforeEach
    void limpiar() {
        limpiarOperacion();
    }

    private Simulador.Resultado simular(String... extra) throws Exception {
        String[] base = {"--velocidad=0", "--espera-final=30", "--outbox=memoria", "--data=" + dataDir,
                "--salida=" + tmp, "--corrida=e2e-" + UUID.randomUUID(), "--reintento-inicial-ms=20"};
        String[] args = new String[base.length + extra.length];
        System.arraycopy(base, 0, args, 0, base.length);
        System.arraycopy(extra, 0, args, base.length, extra.length);
        Opciones o = Opciones.desdeArgs(args);
        try (TransporteHttp http = new TransporteHttp("http://localhost:" + puerto);
             RegistroEmitidos registro = new RegistroEmitidos(o.archivoRegistro(), false)) {
            return new Simulador(o, topologia, CatalogoEventosCampo.porDefecto(), http, AlmacenOutbox.enMemoria(), registro,
                    Clock.systemUTC()).ejecutar();
        }
    }

    /** Ids de datagramas en el registro de emitidos (excluye los reportes de campo) con su resultado. */
    private Set<UUID> idsConfirmados(Path registro) throws Exception {
        Set<UUID> ids = new HashSet<>();
        List<String> lineas = Files.readAllLines(registro);
        for (String l : lineas.subList(1, lineas.size())) {
            String[] f = l.split(",");
            if (f[6].equals("ACEPTADO") && !f[2].equals("FUSIBLE_PRIMARIO_FUNDIDO")) {
                ids.add(UUID.fromString(f[0]));
            }
        }
        return ids;
    }

    @Test
    void elPilotoCompletoLlegaSinPerdidasYLosEventosCambianElEstado() throws Exception {
        Simulador.Resultado r = simular("--duracion=120", "--evento=LAST_GASP@30:T-201+60",
                "--evento=REPORTE@30:FUSIBLE_PRIMARIO_FUNDIDO:T-101:SM-0002:CUAD-01");

        // conciliación: lo emitido = lo confirmado = lo persistido
        long reportes = 1;
        assertThat(r.registro().sinConfirmar()).isZero();
        assertThat(r.registro().rechazados()).isZero();
        assertThat(r.registro().duplicados()).isZero();
        assertThat(r.registro().aceptados()).isEqualTo(r.registro().emitidos());
        long datagramas = r.registro().emitidos() - reportes;
        assertThat(contar("operacion.lectura")).isEqualTo(datagramas);
        assertThat(jdbc.queryForObject("SELECT count(DISTINCT datagrama_id) FROM operacion.lectura", Long.class))
                .isEqualTo(datagramas);
        Set<UUID> emitidos = idsConfirmados(tmp.resolve("registro-emitidos.csv"));
        Set<UUID> enBd = new HashSet<>(jdbc.queryForList("SELECT datagrama_id FROM operacion.lectura", UUID.class));
        assertThat(enBd).isEqualTo(emitidos);
        // latencias calculables con las tres marcas de tiempo
        // emitido_en y recibido_en usan el reloj de esta JVM; persistido_en es el de la base (en Docker puede tener un
        // desfase con el del anfitrión), así que solo se exige que exista
        assertThat(jdbc.queryForObject("SELECT count(*) FROM operacion.lectura WHERE recibido_en < emitido_en "
                + "OR persistido_en IS NULL", Long.class)).isZero();

        // eventos y estado: LAST_GASP de T-201 (corte y restablecimiento) y el reporte de fusible
        assertThat(jdbc.queryForObject("SELECT count(*) FROM operacion.evento WHERE codigo = 'LAST_GASP' "
                + "AND transformador_id = 'T-201'", Long.class)).isEqualTo(9);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM operacion.cambio_estado WHERE tipo_elemento = 'TRANSFORMADOR' "
                + "AND elemento_id = 'T-201' AND estado_nuevo = 'CORTE'", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM operacion.cambio_estado WHERE tipo_elemento = 'TRANSFORMADOR' "
                + "AND elemento_id = 'T-201' AND estado_nuevo = 'NORMAL'", Long.class)).isEqualTo(1);
        assertThat(cache.transformador("T-201").estado().name()).isEqualTo("NORMAL");   // se restableció al volver a transmitir
        assertThat(jdbc.queryForObject("SELECT count(*) FROM operacion.evento WHERE origen = 'REPORTE_CAMPO' "
                + "AND codigo = 'FUSIBLE_PRIMARIO_FUNDIDO'", Long.class)).isEqualTo(1);
    }

    @Test
    void conFactorKLosSinteticosLleganSinPerdidas() throws Exception {
        Simulador.Resultado r = simular("--duracion=60", "--k=10");
        assertThat(r.dispositivosReales() + r.dispositivosSinteticos()).isEqualTo(7200);
        assertThat(r.registro().sinConfirmar()).isZero();
        assertThat(r.registro().rechazados()).isZero();
        assertThat(contar("operacion.lectura")).isEqualTo(r.registro().emitidos()).isEqualTo(14400);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM operacion.lectura WHERE dispositivo_id LIKE 'SYN-%'", Long.class))
                .isEqualTo(6480L * 2);
    }
}
