package co.edu.smartgrid.distribuida.analytics;

import co.edu.smartgrid.comun.balance.BalanceCircuito;
import co.edu.smartgrid.comun.balance.BalanceTransformador;
import co.edu.smartgrid.comun.energia.EnergiaMensual;
import co.edu.smartgrid.comun.energia.PotenciaMensual;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import smartgrid.analytics.CircuitBalanceRow;
import smartgrid.analytics.CriticalRow;
import smartgrid.analytics.ExecutionState;
import smartgrid.analytics.TransformerBalanceRow;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Persistencia de las ejecuciones y de los resultados de R7 en el DataWarehouse (esquema {@code analitica}). */
@Repository
public class AnalisisRepository {

    private final JdbcTemplate jdbc;

    public AnalisisRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static Date mes(YearMonth m) {
        return Date.valueOf(m.atDay(1));
    }

    public void crear(UUID id, int trabajadores, Instant inicio) {
        jdbc.update("INSERT INTO analitica.ejecucion (ejecucion_id, implementacion, trabajadores, inicio) "
                + "VALUES (?, 'DISTRIBUIDO', ?, ?)", id, trabajadores, Timestamp.from(inicio));
    }

    public void terminar(UUID id, long lecturas, int trabajadores, Instant fin) {
        jdbc.update("UPDATE analitica.ejecucion SET lecturas = ?, trabajadores = ?, fin = ?, estado = 'COMPLETADA' "
                + "WHERE ejecucion_id = ?", lecturas, trabajadores, Timestamp.from(fin), id);
    }

    public void fallar(UUID id, String error, Instant fin) {
        jdbc.update("UPDATE analitica.ejecucion SET fin = ?, estado = 'FALLIDA', error = ? WHERE ejecucion_id = ?",
                Timestamp.from(fin), error, id);
    }

    /** Las ejecuciones que quedaron en curso cuando el coordinador se cayó no se reanudan (ADR 0019). */
    public int marcarHuerfanasComoFallidas(Instant fin) {
        return jdbc.update("UPDATE analitica.ejecucion SET fin = ?, estado = 'FALLIDA', "
                + "error = 'El coordinador se reinició durante la ejecución' WHERE estado = 'EN_CURSO'",
                Timestamp.from(fin));
    }

    public void guardarEnergia(UUID id, Map<String, Map<YearMonth, PotenciaMensual>> potencia) {
        List<PotenciaMensual> filas = potencia.values().stream().flatMap(m -> m.values().stream()).toList();
        jdbc.batchUpdate("INSERT INTO analitica.energia_mensual (ejecucion_id, dispositivo_id, mes, suma_potencia_w, "
                + "lecturas, energia_kwh) VALUES (?, ?, ?, ?, ?, ?)", filas, 1000, (ps, p) -> {
            ps.setObject(1, id);
            ps.setString(2, p.dispositivoId());
            ps.setDate(3, mes(p.mes()));
            ps.setLong(4, p.sumaPotenciaW());
            ps.setInt(5, p.lecturas());
            ps.setBigDecimal(6, EnergiaMensual.kwh(p.sumaPotenciaW()));
        });
    }

    public void guardarBalances(UUID id, List<BalanceTransformador> balances) {
        jdbc.batchUpdate("INSERT INTO analitica.balance_transformador (ejecucion_id, transformador_id, circuito_id, mes, "
                + "energia_inyectada_kwh, energia_registrada_kwh, perdidas_kwh, porcentaje_perdidas, clasificacion, calidad) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", balances, 500, (ps, b) -> {
            ps.setObject(1, id);
            ps.setString(2, b.transformadorId());
            ps.setString(3, b.circuitoId());
            ps.setDate(4, mes(b.mes()));
            ps.setBigDecimal(5, b.inyectadaKwh());
            ps.setBigDecimal(6, b.registradaKwh());
            ps.setBigDecimal(7, b.perdidasKwh());
            ps.setBigDecimal(8, b.porcentajePerdidas());
            ps.setString(9, b.clasificacion());
            ps.setString(10, b.calidad().name());
        });
    }

    public void guardarBalancesCircuito(UUID id, List<BalanceCircuito> balances) {
        List<BalanceCircuito> con = balances.stream().filter(b -> b.perdidasKwh() != null).toList();
        jdbc.batchUpdate("INSERT INTO analitica.balance_circuito (ejecucion_id, circuito_id, mes, energia_inyectada_kwh, "
                + "energia_registrada_kwh, perdidas_kwh, porcentaje_perdidas) VALUES (?, ?, ?, ?, ?, ?, ?)", con, 500,
                (ps, b) -> {
            ps.setObject(1, id);
            ps.setString(2, b.circuitoId());
            ps.setDate(3, mes(b.mes()));
            ps.setBigDecimal(4, b.inyectadaKwh());
            ps.setBigDecimal(5, b.registradaKwh());
            ps.setBigDecimal(6, b.perdidasKwh());
            ps.setBigDecimal(7, b.porcentajePerdidas());
        });
    }

    public void guardarCritico(UUID id, String tipo, String elemento, YearMonth primerMes, int meses) {
        jdbc.update("INSERT INTO analitica.critico (ejecucion_id, tipo_elemento, elemento_id, primer_mes, meses_alto_riesgo) "
                + "VALUES (?, ?, ?, ?, ?)", id, tipo, elemento, mes(primerMes), meses);
    }

    // ---- consultas (ya en los tipos del contrato Slice: montos como texto decimal, nulos como cadena vacía) -----------

    private static String texto(Timestamp t) {
        return t == null ? "" : t.toInstant().toString();
    }

    private static ExecutionState ejecucion(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        long lecturas = rs.getLong("lecturas");
        boolean sinLecturas = rs.wasNull();
        String error = rs.getString("error");
        return new ExecutionState(rs.getObject("ejecucion_id", UUID.class).toString(), rs.getString("implementacion"),
                rs.getInt("trabajadores"), rs.getString("estado"), texto(rs.getTimestamp("inicio")),
                texto(rs.getTimestamp("fin")), sinLecturas ? -1 : lecturas, error == null ? "" : error);
    }

    public Optional<ExecutionState> buscar(UUID id) {
        return jdbc.query("SELECT * FROM analitica.ejecucion WHERE ejecucion_id = ?", AnalisisRepository::ejecucion, id)
                .stream().findFirst();
    }

    public List<ExecutionState> listar() {
        return jdbc.query("SELECT * FROM analitica.ejecucion ORDER BY inicio DESC", AnalisisRepository::ejecucion);
    }

    public List<TransformerBalanceRow> balanceTransformadores(UUID id, String circuito, String transformador, String mes) {
        return jdbc.query("SELECT transformador_id, circuito_id, to_char(mes, 'YYYY-MM') AS mes, "
                + "energia_inyectada_kwh::text AS iny, energia_registrada_kwh::text AS reg, "
                + "COALESCE(perdidas_kwh::text, '') AS per, COALESCE(porcentaje_perdidas::text, '') AS pct, "
                + "COALESCE(clasificacion, '') AS cla, calidad "
                + "FROM analitica.balance_transformador WHERE ejecucion_id = ? AND (?::text IS NULL OR circuito_id = ?) "
                + "AND (?::text IS NULL OR transformador_id = ?) AND (?::text IS NULL OR to_char(mes, 'YYYY-MM') = ?) "
                + "ORDER BY analitica.balance_transformador.mes, transformador_id",
                (rs, n) -> new TransformerBalanceRow(rs.getString("transformador_id"), rs.getString("circuito_id"),
                        rs.getString("mes"), rs.getString("iny"), rs.getString("reg"), rs.getString("per"),
                        rs.getString("pct"), rs.getString("cla"), rs.getString("calidad")),
                id, vacioANulo(circuito), vacioANulo(circuito), vacioANulo(transformador), vacioANulo(transformador),
                vacioANulo(mes), vacioANulo(mes));
    }

    public List<CircuitBalanceRow> balanceCircuitos(UUID id, String circuito, String mes) {
        return jdbc.query("SELECT circuito_id, to_char(mes, 'YYYY-MM') AS mes, energia_inyectada_kwh::text AS iny, "
                + "energia_registrada_kwh::text AS reg, perdidas_kwh::text AS per, porcentaje_perdidas::text AS pct "
                + "FROM analitica.balance_circuito WHERE ejecucion_id = ? AND (?::text IS NULL OR circuito_id = ?) "
                + "AND (?::text IS NULL OR to_char(mes, 'YYYY-MM') = ?) ORDER BY analitica.balance_circuito.mes, circuito_id",
                (rs, n) -> new CircuitBalanceRow(rs.getString("circuito_id"), rs.getString("mes"), rs.getString("iny"),
                        rs.getString("reg"), rs.getString("per"), rs.getString("pct")),
                id, vacioANulo(circuito), vacioANulo(circuito), vacioANulo(mes), vacioANulo(mes));
    }

    public List<CriticalRow> criticos(UUID id) {
        return jdbc.query("SELECT tipo_elemento, elemento_id, to_char(primer_mes, 'YYYY-MM') AS primer_mes, "
                + "meses_alto_riesgo FROM analitica.critico WHERE ejecucion_id = ? ORDER BY tipo_elemento DESC, elemento_id",
                (rs, n) -> new CriticalRow(rs.getString("tipo_elemento"), rs.getString("elemento_id"),
                        rs.getString("primer_mes"), rs.getInt("meses_alto_riesgo")), id);
    }

    private static String vacioANulo(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
