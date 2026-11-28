package co.edu.smartgrid.comun;

import co.edu.smartgrid.comun.balance.AnalisisAnual;
import co.edu.smartgrid.comun.balance.AnalisisAnual.CriticoDetalle;
import co.edu.smartgrid.comun.balance.AnalisisAnual.Resultado;
import org.junit.jupiter.api.Test;

import java.time.YearMonth;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class AnalisisAnualTest {

    private final Resultado r = AnalisisAnual.calcular(DatosDePrueba.topologia(), DatosDePrueba.potencia());

    @Test
    void daLas960FilasDeBalanceDeTransformadorYLas48DeCircuito() {
        assertThat(r.balancesTransformador()).hasSize(960);
        assertThat(r.balancesCircuito()).hasSize(48);
    }

    @Test
    void losCriticosSonLosCincoTransformadoresYSusCuatroCircuitos() {
        List<CriticoDetalle> transformadores = r.criticos().stream()
                .filter(c -> c.tipo().equals("TRANSFORMADOR")).toList();
        List<CriticoDetalle> circuitos = r.criticos().stream().filter(c -> c.tipo().equals("CIRCUITO")).toList();

        assertThat(transformadores).extracting(CriticoDetalle::elementoId)
                .containsExactly("T-102", "T-115", "T-205", "T-308", "T-412");
        assertThat(circuitos).hasSize(4);
        assertThat(circuitos).extracting(CriticoDetalle::elementoId).containsExactly("MT-01", "MT-02", "MT-03", "MT-04");
    }

    @Test
    void elPrimerMesDelCriticoEsElInicioDelPrimerParConsecutivoYSeCuentanSusMesesEnAltoRiesgo() {
        // Según calidad-datos.md: T-412, T-308 y T-205 entran en ALTO RIESGO en febrero, abril y agosto y siguen hasta diciembre
        CriticoDetalle t412 = r.criticos().stream().filter(c -> c.elementoId().equals("T-412")).findFirst().orElseThrow();
        CriticoDetalle t308 = r.criticos().stream().filter(c -> c.elementoId().equals("T-308")).findFirst().orElseThrow();
        CriticoDetalle t205 = r.criticos().stream().filter(c -> c.elementoId().equals("T-205")).findFirst().orElseThrow();
        assertThat(t412.primerMes()).isEqualTo(YearMonth.of(2025, 2));
        assertThat(t412.mesesAltoRiesgo()).isEqualTo(11);
        assertThat(t308.primerMes()).isEqualTo(YearMonth.of(2025, 4));
        assertThat(t308.mesesAltoRiesgo()).isEqualTo(9);
        assertThat(t205.primerMes()).isEqualTo(YearMonth.of(2025, 8));
        assertThat(t205.mesesAltoRiesgo()).isEqualTo(5);
    }

    @Test
    void elCircuitoCriticoTomaElMenorPrimerMesYLaSumaDeMesesDeSusCriticos() {
        Set<String> deMt04 = Set.of("T-412");
        CriticoDetalle mt04 = r.criticos().stream().filter(c -> c.elementoId().equals("MT-04")).findFirst().orElseThrow();
        CriticoDetalle t412 = r.criticos().stream().filter(c -> c.elementoId().equals("T-412")).findFirst().orElseThrow();
        assertThat(deMt04).contains(t412.elementoId());
        assertThat(mt04.primerMes()).isEqualTo(t412.primerMes());
        assertThat(mt04.mesesAltoRiesgo()).isEqualTo(t412.mesesAltoRiesgo());
    }
}
