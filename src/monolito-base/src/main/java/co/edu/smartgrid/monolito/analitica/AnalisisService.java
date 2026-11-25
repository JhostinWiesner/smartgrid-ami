package co.edu.smartgrid.monolito.analitica;

import co.edu.smartgrid.comun.balance.Balance;
import co.edu.smartgrid.comun.balance.BalanceCircuito;
import co.edu.smartgrid.comun.balance.BalanceTransformador;
import co.edu.smartgrid.comun.balance.ClasificacionPerdidas;
import co.edu.smartgrid.comun.balance.Criticos;
import co.edu.smartgrid.comun.energia.AcumuladorPotencia;
import co.edu.smartgrid.comun.modelo.Circuito;
import co.edu.smartgrid.comun.topologia.Topologia;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * DataProcessor: análisis anual de R7, secuencial (un hilo, un disco). Recorre {@code analitica.lectura_historica} con un
 * cursor JDBC en streaming (autocommit en falso, {@code fetchSize}); la lógica (energía por integral de potencia,
 * balance, clasificación y críticos) es la de {@code comun}: no hay {@code SUM} ni {@code GROUP BY} en SQL.
 * Corre en un hilo propio (la petición responde 202) y solo admite una ejecución a la vez.
 */
@Service
public class AnalisisService {

    /** Ya hay un análisis en curso. */
    public static class EnCurso extends RuntimeException {
        public EnCurso(UUID actual) {
            super("Ya hay un análisis en curso: " + actual);
        }
    }

    private static final Logger LOG = LoggerFactory.getLogger(AnalisisService.class);
    private static final String RECORRIDO = "SELECT dispositivo_id, transformador_id, ts, potencia_w "
            + "FROM analitica.lectura_historica";

    private final DataSource dataSource;
    private final Topologia topologia;
    private final AnalisisRepository repo;
    private final int fetchSize;
    private final long retardoInicialMs;

    private final AtomicBoolean enCurso = new AtomicBoolean();
    private final AtomicLong procesadas = new AtomicLong();
    private volatile UUID actual;

    public AnalisisService(DataSource dataSource, Topologia topologia, AnalisisRepository repo,
                           @Value("${smartgrid.analitica.fetch-size:10000}") int fetchSize,
                           @Value("${smartgrid.analitica.retardo-inicial-ms:0}") long retardoInicialMs) {
        this.dataSource = dataSource;
        this.topologia = topologia;
        this.repo = repo;
        this.fetchSize = fetchSize;
        this.retardoInicialMs = retardoInicialMs;
    }

    /** Crea la ejecución y la lanza en un hilo propio. @throws EnCurso si ya hay otra corriendo */
    public UUID iniciar() {
        if (!enCurso.compareAndSet(false, true)) {
            throw new EnCurso(actual);
        }
        UUID id = UUID.randomUUID();
        Instant inicio = Instant.now();
        try {
            repo.crear(id, inicio);
        } catch (RuntimeException e) {
            enCurso.set(false);
            throw e;
        }
        actual = id;
        procesadas.set(0);
        Thread hilo = new Thread(() -> ejecutar(id, inicio), "analisis-" + id);
        hilo.setDaemon(true);
        hilo.start();
        return id;
    }

    /** Lecturas recorridas hasta ahora si {@code id} es la ejecución en curso; -1 si no. */
    public long procesadas(UUID id) {
        return enCurso.get() && id.equals(actual) ? procesadas.get() : -1;
    }

    public boolean hayEnCurso() {
        return enCurso.get();
    }

    private void ejecutar(UUID id, Instant inicio) {
        try {
            if (retardoInicialMs > 0) {
                Thread.sleep(retardoInicialMs);
            }
            long lecturas = calcularYGuardar(id);
            repo.terminar(id, lecturas, Instant.now());
            LOG.info("Análisis {} terminado: {} lecturas en {} ms", id, lecturas,
                    Instant.now().toEpochMilli() - inicio.toEpochMilli());
        } catch (Throwable e) {
            LOG.error("Análisis {} falló", id, e);
            try {
                repo.fallar(id, String.valueOf(e.getMessage()), Instant.now());
            } catch (RuntimeException ignorada) {
                LOG.error("No se pudo registrar el fallo del análisis {}", id, ignorada);
            }
        } finally {
            enCurso.set(false);
        }
    }

    private long calcularYGuardar(UUID id) throws Exception {
        AcumuladorPotencia acumulador = new AcumuladorPotencia();
        long lecturas = 0;
        try (Connection con = dataSource.getConnection()) {
            con.setAutoCommit(false);                       // necesario para el cursor en streaming
            try (PreparedStatement ps = con.prepareStatement(RECORRIDO, ResultSet.TYPE_FORWARD_ONLY,
                    ResultSet.CONCUR_READ_ONLY)) {
                ps.setFetchSize(fetchSize);
                try (ResultSet rs = ps.executeQuery()) {
                    long desde = Long.MIN_VALUE;
                    long hasta = Long.MIN_VALUE;
                    YearMonth mes = null;
                    while (rs.next()) {
                        long ms = rs.getTimestamp(3).getTime();
                        if (ms < desde || ms >= hasta) {      // solo se recalcula el mes al cruzar un límite
                            mes = YearMonth.from(Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC));
                            desde = mes.atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
                            hasta = mes.plusMonths(1).atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
                        }
                        acumulador.agregar(rs.getString(1), rs.getString(2), mes, rs.getInt(4));
                        procesadas.set(++lecturas);
                    }
                }
            }
            con.commit();
        }
        var potencia = acumulador.resultado();
        List<BalanceTransformador> balances = Balance.calcular(topologia, potencia);
        List<BalanceCircuito> circuitos = Balance.circuitos(topologia, balances);
        repo.guardarEnergia(id, potencia);
        repo.guardarBalances(id, balances);
        repo.guardarBalancesCircuito(id, circuitos);
        guardarCriticos(id, balances);
        return lecturas;
    }

    /**
     * Transformador crítico: ALTO RIESGO en 2 o más meses consecutivos; {@code primer_mes} = primer mes del primer par
     * consecutivo y {@code meses_alto_riesgo} = total de meses en ALTO RIESGO. Circuito crítico: el menor
     * {@code primer_mes} de sus transformadores críticos y la suma de sus meses.
     */
    private void guardarCriticos(UUID id, List<BalanceTransformador> balances) {
        Set<String> criticos = Criticos.transformadoresCriticos(balances);
        Map<String, TreeSet<YearMonth>> altos = new java.util.HashMap<>();
        for (BalanceTransformador b : balances) {
            if (criticos.contains(b.transformadorId()) && ClasificacionPerdidas.esAltoRiesgo(b.clasificacion())) {
                altos.computeIfAbsent(b.transformadorId(), k -> new TreeSet<>()).add(b.mes());
            }
        }
        Map<String, YearMonth> primerMes = new java.util.HashMap<>();
        List<String> ordenados = new ArrayList<>(criticos);
        ordenados.sort(String::compareTo);
        for (String t : ordenados) {
            TreeSet<YearMonth> meses = altos.get(t);
            YearMonth primero = meses.stream().filter(m -> meses.contains(m.plusMonths(1))).findFirst().orElseThrow();
            primerMes.put(t, primero);
            repo.guardarCritico(id, "TRANSFORMADOR", t, primero, meses.size());
        }
        for (String circuito : new TreeSet<>(Criticos.circuitosCriticos(topologia, criticos))) {
            Circuito c = topologia.circuito(circuito);
            List<String> suyos = c.transformadorIds().stream().filter(criticos::contains).toList();
            YearMonth primero = suyos.stream().map(primerMes::get).min(YearMonth::compareTo).orElseThrow();
            int meses = suyos.stream().mapToInt(t -> altos.get(t).size()).sum();
            repo.guardarCritico(id, "CIRCUITO", circuito, primero, meses);
        }
    }
}
