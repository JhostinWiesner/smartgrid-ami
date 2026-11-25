package co.edu.smartgrid.monolito.analitica;

import co.edu.smartgrid.comun.balance.BalanceCircuito;
import co.edu.smartgrid.comun.balance.BalanceTransformador;
import co.edu.smartgrid.comun.energia.EnergiaMensual;
import co.edu.smartgrid.comun.energia.PotenciaMensual;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** PersistenceAPI del análisis: ejecuciones y resultados de R7 (esquema {@code analitica}). */
@Repository
public class AnalisisRepository {

    /** Fila de {@code analitica.ejecucion}. */
    public record Ejecucion(UUID id, String implementacion, int trabajadores, Long lecturas, Instant inicio,
                            Instant fin, String estado, String error) { }

    private final JdbcTemplate jdbc;

    public AnalisisRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static Date mes(YearMonth m) {
        return Date.valueOf(m.atDay(1));
    }

    public void crear(UUID id, Instant inicio) {
        jdbc.update("INSERT INTO analitica.ejecucion (ejecucion_id, implementacion, trabajadores, inicio) "
                + "VALUES (?, 'MONOLITO', 1, ?)", id, Timestamp.from(inicio));
    }

    public void terminar(UUID id, long lecturas, Instant fin) {
        jdbc.update("UPDATE analitica.ejecucion SET lecturas = ?, fin = ?, estado = 'COMPLETADA' WHERE ejecucion_id = ?",
                lecturas, Timestamp.from(fin), id);
    }

    public void fallar(UUID id, String error, Instant fin) {
        jdbc.update("UPDATE analitica.ejecucion SET fin = ?, estado = 'FALLIDA', error = ? WHERE ejecucion_id = ?",
                Timestamp.from(fin), error, id);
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

    // ---- consultas -----------------------------------------------------------------------------------------------

    private static Ejecucion ejecucion(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        Timestamp fin = rs.getTimestamp("fin");
        long lecturas = rs.getLong("lecturas");
        return new Ejecucion(rs.getObject("ejecucion_id", UUID.class), rs.getString("implementacion"),
                rs.getInt("trabajadores"), rs.wasNull() ? null : lecturas, rs.getTimestamp("inicio").toInstant(),
                fin == null ? null : fin.toInstant(), rs.getString("estado"), rs.getString("error"));
    }

    public Optional<Ejecucion> buscar(UUID id) {
        return jdbc.query("SELECT * FROM analitica.ejecucion WHERE ejecucion_id = ?", AnalisisRepository::ejecucion, id)
                .stream().findFirst();
    }

    public List<Ejecucion> listar() {
        return jdbc.query("SELECT * FROM analitica.ejecucion ORDER BY inicio DESC", AnalisisRepository::ejecucion);
    }

    public List<Map<String, Object>> balanceTransformadores(UUID id, String circuito, String transformador, String mes) {
        return jdbc.queryForList("SELECT transformador_id, circuito_id, to_char(mes, 'YYYY-MM') AS mes, "
                + "energia_inyectada_kwh, energia_registrada_kwh, perdidas_kwh, porcentaje_perdidas, clasificacion, calidad "
                + "FROM analitica.balance_transformador WHERE ejecucion_id = ? AND (?::text IS NULL OR circuito_id = ?) "
                + "AND (?::text IS NULL OR transformador_id = ?) AND (?::text IS NULL OR to_char(mes, 'YYYY-MM') = ?) "
                + "ORDER BY mes, transformador_id", id, circuito, circuito, transformador, transformador, mes, mes);
    }

    public List<Map<String, Object>> balanceCircuitos(UUID id, String circuito, String mes) {
        return jdbc.queryForList("SELECT circuito_id, to_char(mes, 'YYYY-MM') AS mes, energia_inyectada_kwh, "
                + "energia_registrada_kwh, perdidas_kwh, porcentaje_perdidas FROM analitica.balance_circuito "
                + "WHERE ejecucion_id = ? AND (?::text IS NULL OR circuito_id = ?) "
                + "AND (?::text IS NULL OR to_char(mes, 'YYYY-MM') = ?) ORDER BY mes, circuito_id", id, circuito, circuito,
                mes, mes);
    }

    public List<Map<String, Object>> criticos(UUID id) {
        return jdbc.queryForList("SELECT tipo_elemento, elemento_id, to_char(primer_mes, 'YYYY-MM') AS primer_mes, "
                + "meses_alto_riesgo FROM analitica.critico WHERE ejecucion_id = ? ORDER BY tipo_elemento DESC, elemento_id",
                id);
    }
}
