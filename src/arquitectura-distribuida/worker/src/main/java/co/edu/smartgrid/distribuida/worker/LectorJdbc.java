package co.edu.smartgrid.distribuida.worker;

import co.edu.smartgrid.comun.energia.AcumuladorPotencia;
import co.edu.smartgrid.comun.energia.PotenciaMensual;
import co.edu.smartgrid.distribuida.worker.LectorParticion.Parcial;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * Recorre la partición mensual de {@code analitica.lectura_historica} con un cursor JDBC en streaming (autocommit en falso,
 * {@code fetchSize}) y acumula con {@link AcumuladorPotencia} de {@code comun}: sin {@code SUM} ni {@code GROUP BY} en SQL
 * (mismo algoritmo que el monolito, ADR 0012). Solo lee: el único que escribe resultados es el coordinador (ADR 0019).
 */
public final class LectorJdbc implements LectorParticion {

    static final int ANIO = 2025;

    private final String url;
    private final Properties credenciales = new Properties();
    private final int fetchSize;

    public LectorJdbc(String url, String usuario, String clave, int fetchSize) {
        this.url = url;
        credenciales.setProperty("user", usuario);
        credenciales.setProperty("password", clave);
        this.fetchSize = fetchSize;
    }

    static String particion(int mes) {
        return String.format("analitica.lectura_historica_%d_%02d", ANIO, mes);
    }

    @Override
    public Parcial leer(int mes) throws Exception {
        if (mes < 1 || mes > 12) {
            throw new IllegalArgumentException("mes fuera de rango: " + mes);
        }
        YearMonth ym = YearMonth.of(ANIO, mes);
        AcumuladorPotencia acumulador = new AcumuladorPotencia();
        long filas = 0;
        try (Connection con = DriverManager.getConnection(url, credenciales)) {
            con.setAutoCommit(false);                          // necesario para el cursor en streaming
            try (PreparedStatement ps = con.prepareStatement(
                    "SELECT dispositivo_id, transformador_id, potencia_w FROM " + particion(mes),
                    ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY)) {
                ps.setFetchSize(fetchSize);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        acumulador.agregar(rs.getString(1), rs.getString(2), ym, rs.getInt(3));
                        filas++;
                    }
                }
            }
            con.commit();
        }
        List<PotenciaMensual> sumas = new ArrayList<>();
        acumulador.resultado().values().forEach(m -> sumas.addAll(m.values()));
        return new Parcial(sumas, filas);
    }
}
