package co.edu.smartgrid.comun;

import co.edu.smartgrid.comun.balance.Balance;
import co.edu.smartgrid.comun.balance.BalanceTransformador;
import co.edu.smartgrid.comun.energia.LectorPotenciaMensual;
import co.edu.smartgrid.comun.energia.PotenciaMensual;
import co.edu.smartgrid.comun.topologia.Topologia;

import java.nio.file.Path;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

/** Carga (una sola vez) los CSV de data/ para las pruebas. */
public final class DatosDePrueba {

    public static final Path DATA = Path.of(System.getProperty("data.dir", "../../data"));

    private static Topologia topologia;
    private static Map<String, Map<YearMonth, PotenciaMensual>> potencia;
    private static List<BalanceTransformador> balances;

    private DatosDePrueba() { }

    public static synchronized Topologia topologia() {
        if (topologia == null) {
            topologia = Topologia.cargar(DATA);
        }
        return topologia;
    }

    public static synchronized Map<String, Map<YearMonth, PotenciaMensual>> potencia() {
        if (potencia == null) {
            potencia = LectorPotenciaMensual.leer(DATA.resolve("muestras/potencia_mensual.csv"));
        }
        return potencia;
    }

    public static synchronized List<BalanceTransformador> balances() {
        if (balances == null) {
            balances = Balance.calcular(topologia(), potencia());
        }
        return balances;
    }
}
