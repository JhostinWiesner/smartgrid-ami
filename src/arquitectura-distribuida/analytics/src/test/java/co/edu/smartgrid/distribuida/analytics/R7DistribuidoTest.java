package co.edu.smartgrid.distribuida.analytics;

import co.edu.smartgrid.distribuida.ice.IceHelper;
import co.edu.smartgrid.distribuida.worker.CoordinadorIce;
import co.edu.smartgrid.distribuida.worker.LectorJdbc;
import co.edu.smartgrid.distribuida.worker.LectorParticion;
import co.edu.smartgrid.distribuida.worker.Worker;
import com.zeroc.Ice.Communicator;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import smartgrid.analytics.AnalysisInProgressException;
import smartgrid.analytics.CriticalRow;
import smartgrid.analytics.ExecutionState;
import smartgrid.analytics.ReportsCoordinatorPrx;
import smartgrid.analytics.ReportsServicePrx;
import smartgrid.analytics.TransformerBalanceRow;

import javax.sql.DataSource;
import java.io.BufferedWriter;
import java.io.Reader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * R7 distribuido de extremo a extremo (ADR 0019): PostgreSQL real, servidor Ice real y workers reales. La carga pequeña sale de
 * data/muestras/potencia_mensual.csv (una fila por día, conservando la suma exacta; ver AnalisisTest del monolito). Debe dar
 * las 960 filas de la referencia y los críticos esperados con 1 worker, con 2, y aunque un worker se cuelgue a mitad.
 */
@SpringBootTest(properties = {
        "smartgrid.analytics.ice-endpoints=tcp -h 127.0.0.1 -p 0",
        "smartgrid.analytics.task-timeout-ms=1500"
})
class R7DistribuidoTest {

    private static final Path DATA = Path.of(System.getProperty("smartgrid.data-dir"));

    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16.6");

    static {
        POSTGRES.start();
    }

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    DataSource dataSource;
    @Autowired
    AnalyticsIceServer iceServer;

    @TempDir
    Path tmp;

    private Communicator comunicador;
    private ReportsServicePrx servicio;
    private final List<Worker> workers = new ArrayList<>();
    private final List<Thread> hilos = new ArrayList<>();

    @BeforeEach
    void cargarDatos() throws Exception {
        Path csv = tmp.resolve("telemetria-pequena.csv");
        try (Reader r = Files.newBufferedReader(DATA.resolve("muestras/potencia_mensual.csv"));
             CSVParser p = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build().parse(r);
             BufferedWriter w = Files.newBufferedWriter(csv, StandardCharsets.UTF_8)) {
            w.write("meter_id,transformer_id,timestamp,voltaje_rms,potencia_activa_kw,energia_acumulada_kwh,codigo_evento\n");
            for (CSVRecord rec : p) {
                YearMonth mes = YearMonth.parse(rec.get("mes"));
                long suma = Long.parseLong(rec.get("suma_potencia_w"));
                int dias = mes.lengthOfMonth();
                long base = suma / dias;
                for (int d = 1; d <= dias; d++) {
                    long vatios = d == dias ? suma - base * (dias - 1) : base;
                    w.write(rec.get("meter_id") + "," + rec.get("transformer_id") + "," + mes.atDay(d) + " 00:00:00,120.0,"
                            + BigDecimal.valueOf(vatios, 3).toPlainString() + ",0,NORMAL\n");
                }
            }
        }
        new EtlIngestor(dataSource).cargar(csv, 10_000_000, true);

        comunicador = IceHelper.initialize(Map.of());
        String endpoint = iceServer.publishedEndpointString();
        servicio = ReportsServicePrx.checkedCast(comunicador.stringToProxy("ReportsService:" + endpoint));
    }

    @AfterEach
    void limpiar() throws Exception {
        workers.forEach(Worker::detener);
        for (Thread h : hilos) {
            h.interrupt();
            h.join(3000);
        }
        comunicador.destroy();
        jdbc.update("TRUNCATE analitica.lectura_historica");
        for (String t : List.of("critico", "balance_circuito", "balance_transformador", "energia_mensual", "ejecucion")) {
            jdbc.update("DELETE FROM analitica." + t);
        }
    }

    private String proxyCoordinador() {
        return "ReportsCoordinator:" + iceServer.publishedEndpointString();
    }

    private Worker iniciarWorker(String id, LectorParticion lector) {
        ReportsCoordinatorPrx prx = ReportsCoordinatorPrx.uncheckedCast(comunicador.stringToProxy(proxyCoordinador()));
        Worker w = new Worker(id, new CoordinadorIce(prx), lector, 50);
        Thread h = new Thread(w, id);
        h.setDaemon(true);
        h.start();
        workers.add(w);
        hilos.add(h);
        return w;
    }

    private LectorParticion lectorReal() {
        var ds = (com.zaxxer.hikari.HikariDataSource) dataSource;
        return new LectorJdbc(ds.getJdbcUrl(), ds.getUsername(), ds.getPassword(), 5000);
    }

    private ExecutionState lanzarYEsperar() throws Exception {
        String id = servicio.startAnalysis();
        for (int i = 0; i < 600; i++) {
            ExecutionState e = servicio.getExecution(id);
            if (!e.state.equals("EN_CURSO")) {
                return e;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("el análisis no terminó a tiempo");
    }

    private void verificarResultado(ExecutionState e, int trabajadoresMinimos) throws Exception {
        assertThat(e.state).as(e.error).isEqualTo("COMPLETADA");
        assertThat(e.implementation).isEqualTo("DISTRIBUIDO");
        assertThat(e.workers).isBetween(trabajadoresMinimos, 4);
        assertThat(e.readings).isEqualTo(jdbc.queryForObject("SELECT count(*) FROM analitica.lectura_historica", Long.class));
        assertThat(e.finishedAt).isNotEmpty();

        TransformerBalanceRow[] filas = servicio.getTransformerBalance(e.executionId, "", "", "");
        assertThat(filas).hasSize(960);
        Map<String, TransformerBalanceRow> calculado = new HashMap<>();
        for (TransformerBalanceRow f : filas) {
            calculado.put(Integer.parseInt(f.month.substring(5)) + "/" + f.transformerId, f);
        }
        BigDecimal tol = new BigDecimal("0.01");
        try (Reader r = Files.newBufferedReader(DATA.resolve("balance_mensual_referencia.csv"));
             CSVParser p = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build().parse(r)) {
            for (CSVRecord ref : p) {
                String k = ref.get("mes") + "/" + ref.get("transformer_id");
                TransformerBalanceRow f = calculado.get(k);
                assertThat(new BigDecimal(f.injectedKwh).subtract(new BigDecimal(ref.get("energia_inyectada_kwh"))).abs())
                        .as(k).isLessThanOrEqualTo(tol);
                assertThat(new BigDecimal(f.registeredKwh)
                        .subtract(new BigDecimal(ref.get("energia_registrada_medidores_kwh"))).abs())
                        .as(k).isLessThanOrEqualTo(tol);
                assertThat(new BigDecimal(f.lossPercent).subtract(new BigDecimal(ref.get("porcentaje_perdidas"))).abs())
                        .as(k).isLessThanOrEqualTo(tol);
                assertThat(f.classification).as(k).isEqualTo(ref.get("clasificacion_analitica"));
            }
        }
        assertThat(servicio.getCircuitBalance(e.executionId, "", "")).hasSize(48);

        CriticalRow[] criticos = servicio.getCriticals(e.executionId);
        List<String> transformadores = new ArrayList<>();
        List<String> circuitos = new ArrayList<>();
        int mesesT = 0;
        for (CriticalRow c : criticos) {
            if (c.elementType.equals("TRANSFORMADOR")) {
                transformadores.add(c.elementId);
                mesesT += c.highRiskMonths;
            } else {
                circuitos.add(c.elementId);
            }
        }
        assertThat(transformadores).containsExactly("T-102", "T-115", "T-205", "T-308", "T-412");
        assertThat(circuitos).containsExactly("MT-01", "MT-02", "MT-03", "MT-04");
        assertThat(mesesT).isEqualTo(42);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM analitica.energia_mensual WHERE ejecucion_id = ?::uuid",
                Long.class, e.executionId)).isEqualTo(720 * 12);
    }

    @Test
    void conUnWorkerDaLas960FilasDeLaReferenciaYLosCriticos() throws Exception {
        iniciarWorker("w1", lectorReal());
        ExecutionState e = lanzarYEsperar();
        verificarResultado(e, 1);
        assertThat(e.workers).isEqualTo(1);
    }

    @Test
    void conDosWorkersDaElMismoResultado() throws Exception {
        iniciarWorker("w1", lectorReal());
        iniciarWorker("w2", lectorReal());
        ExecutionState e = lanzarYEsperar();
        verificarResultado(e, 1);
    }

    @Test
    void siUnWorkerSeCuelgaConUnaTareaOtraWorkerLaTomaYElResultadoNoCambia() throws Exception {
        AtomicBoolean colgado = new AtomicBoolean();
        LectorParticion real = lectorReal();
        // el primer worker se queda dormido para siempre con la primera tarea que recibe (como un proceso caído)
        iniciarWorker("w-caido", mes -> {
            colgado.set(true);
            Thread.sleep(Long.MAX_VALUE);
            return real.leer(mes);
        });
        for (int i = 0; i < 100 && !colgado.get(); i++) {
            Thread.sleep(20);
        }
        iniciarWorker("w-sano", real);
        ExecutionState e = lanzarYEsperar();
        verificarResultado(e, 1);
        assertThat(e.workers).isEqualTo(1);       // solo el sano entregó resultados
    }

    @Test
    void unaSegundaEjecucionSimultaneaSeRechaza() throws Exception {
        // sin workers la primera queda en curso
        String id = servicio.startAnalysis();
        assertThatThrownBy(() -> servicio.startAnalysis()).isInstanceOf(AnalysisInProgressException.class);
        assertThat(servicio.getExecution(id).state).isEqualTo("EN_CURSO");

        // se termina la ejecución para no dejar estado en el servicio compartido entre pruebas
        iniciarWorker("w1", lectorReal());
        for (int i = 0; i < 600 && servicio.getExecution(id).state.equals("EN_CURSO"); i++) {
            Thread.sleep(100);
        }
        assertThat(servicio.getExecution(id).state).isEqualTo("COMPLETADA");
    }
}
