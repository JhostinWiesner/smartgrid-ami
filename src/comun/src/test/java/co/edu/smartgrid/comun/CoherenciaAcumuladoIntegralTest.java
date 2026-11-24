package co.edu.smartgrid.comun;

import co.edu.smartgrid.comun.energia.EnergiaMensual;
import co.edu.smartgrid.comun.energia.EnergiaPorAcumulado;
import co.edu.smartgrid.comun.energia.LectorLecturas;
import co.edu.smartgrid.comun.energia.PotenciaMensual;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Coherencia entre el acumulado del dataset y la integral de potencia (por dispositivo y mes). No es la
 * regla de cálculo (ADR 0006): solo comprueba que ambas muestras describen los mismos datos.
 * La tolerancia (1 kWh; el máximo observado es 0.51 en MACRO-T-217, jun) cubre el redondeo a 2 decimales
 * del acumulado, que se arrastra a lo largo de ~86 400 lecturas al mes.
 */
class CoherenciaAcumuladoIntegralTest {

    private static final BigDecimal TOL_KWH = BigDecimal.ONE;

    @Test
    void acumuladoEIntegralDifierenPocoPorDispositivoYMes() {
        var lecturas = LectorLecturas.leer(DatosDePrueba.DATA.resolve("muestras/lecturas_inicio_mes.csv"));
        Map<String, Map<YearMonth, BigDecimal>> porAcumulado = EnergiaPorAcumulado.porDispositivo(lecturas);
        List<String> fuera = new ArrayList<>();
        int comparados = 0;
        for (var d : porAcumulado.entrySet()) {
            for (var m : d.getValue().entrySet()) {
                PotenciaMensual p = DatosDePrueba.potencia().get(d.getKey()).get(m.getKey());
                BigDecimal integral = EnergiaMensual.kwh(p.sumaPotenciaW());
                comparados++;
                if (integral.subtract(m.getValue()).abs().compareTo(TOL_KWH) > 0) {
                    fuera.add(d.getKey() + " " + m.getKey() + " acumulado=" + m.getValue() + " integral=" + integral);
                }
            }
        }
        assertThat(comparados).isEqualTo(720 * 12);
        assertThat(fuera).as("dispositivo-mes con |acumulado − integral| > 1 kWh").isEmpty();
    }
}
