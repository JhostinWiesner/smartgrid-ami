package co.edu.smartgrid.comun;

import co.edu.smartgrid.comun.balance.BalanceTransformador;
import co.edu.smartgrid.comun.balance.CalidadDatos;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.junit.jupiter.api.Test;

import java.io.Reader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Compara las 960 filas (80 transformadores x 12 meses) con balance_mensual_referencia.csv.
 * Energías y porcentaje: ±0.01 (la referencia suma en coma flotante; ver ADR 0006). Clasificación: exacta.
 */
class BalanceReferenciaTest {

    private static final BigDecimal TOL = new BigDecimal("0.01");

    @Test
    void las960FilasCoincidenConLaReferencia() throws Exception {
        Map<String, BalanceTransformador> calculado = DatosDePrueba.balances().stream()
                .collect(Collectors.toMap(b -> clave(b.mes().getMonthValue(), b.transformadorId()),
                        Function.identity()));

        List<String> discrepancias = new ArrayList<>();
        int filas = 0;
        try (Reader r = Files.newBufferedReader(DatosDePrueba.DATA.resolve("balance_mensual_referencia.csv"),
                StandardCharsets.UTF_8);
             CSVParser p = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build().parse(r)) {
            for (CSVRecord ref : p) {
                filas++;
                String k = clave(Integer.parseInt(ref.get("mes")), ref.get("transformer_id"));
                BalanceTransformador b = calculado.get(k);
                if (b == null) {
                    discrepancias.add(k + ": no calculado");
                    continue;
                }
                comparar(discrepancias, k, "inyectada", ref.get("energia_inyectada_kwh"), b.inyectadaKwh());
                comparar(discrepancias, k, "registrada", ref.get("energia_registrada_medidores_kwh"), b.registradaKwh());
                comparar(discrepancias, k, "perdidas", ref.get("perdidas_totales_kwh"), b.perdidasKwh());
                comparar(discrepancias, k, "porcentaje", ref.get("porcentaje_perdidas"), b.porcentajePerdidas());
                if (!ref.get("clasificacion_analitica").equals(b.clasificacion())) {
                    discrepancias.add(k + ": clasificación ref=" + ref.get("clasificacion_analitica")
                            + " calc=" + b.clasificacion());
                }
                if (!ref.get("circuit_id").equals(b.circuitoId())) {
                    discrepancias.add(k + ": circuito ref=" + ref.get("circuit_id") + " calc=" + b.circuitoId());
                }
                if (b.calidad() != CalidadDatos.COMPLETO) {
                    discrepancias.add(k + ": calidad " + b.calidad());
                }
            }
        }
        assertThat(filas).isEqualTo(960);
        assertThat(calculado).hasSize(960);
        assertThat(discrepancias).as("filas fuera de ±0.01 frente a la referencia").isEmpty();
    }

    private static String clave(int mes, String t) {
        return mes + "/" + t;
    }

    private static void comparar(List<String> out, String clave, String campo, String ref, BigDecimal calc) {
        BigDecimal esperado = new BigDecimal(ref);
        if (esperado.subtract(calc).abs().compareTo(TOL) > 0) {
            out.add(clave + " " + campo + ": ref=" + ref + " calc=" + calc.toPlainString());
        }
    }
}
