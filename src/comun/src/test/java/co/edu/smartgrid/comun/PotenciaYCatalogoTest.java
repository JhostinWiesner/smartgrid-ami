package co.edu.smartgrid.comun;

import co.edu.smartgrid.comun.energia.AcumuladorPotencia;
import co.edu.smartgrid.comun.energia.Lectura;
import co.edu.smartgrid.comun.energia.Potencia;
import co.edu.smartgrid.comun.usuarios.CargadorUsuarios;
import co.edu.smartgrid.comun.usuarios.Rol;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.util.HashSet;
import java.util.Random;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PotenciaYCatalogoTest {

    // ---- Potencia.vatios ---------------------------------------------------------------------------------

    @Test
    void kwAVatiosEsExacto() {
        assertThat(Potencia.vatios("0.818")).isEqualTo(818);
        assertThat(Potencia.vatios("12.6")).isEqualTo(12_600);
        assertThat(Potencia.vatios("1")).isEqualTo(1_000);
        assertThat(Potencia.vatios("20.840")).isEqualTo(20_840);
        assertThat(Potencia.vatios("0.030")).isEqualTo(30);
        assertThat(Potencia.vatios(".5")).isEqualTo(500);
        assertThat(Potencia.vatios("5.")).isEqualTo(5_000);
        assertThat(Potencia.vatios("+0.25")).isEqualTo(250);
    }

    @Test
    void masDeTresDecimalesRedondeaHalfUpComoBigDecimal() {
        assertThat(Potencia.vatios("0.0005")).isEqualTo(1);
        assertThat(Potencia.vatios("0.0004")).isEqualTo(0);
        assertThat(Potencia.vatios("0.8184999")).isEqualTo(818);   // 818.4999 → 818
        assertThat(Potencia.vatios("0.8185")).isEqualTo(819);
        assertThat(Potencia.vatios("-0.0005")).isEqualTo(-1);       // alejándose de cero
        assertThat(Potencia.vatios("-0.5")).isEqualTo(-500);
    }

    @Test
    void textoNoNumericoFalla() {
        assertThatThrownBy(() -> Potencia.vatios("")).isInstanceOf(NumberFormatException.class);
        assertThatThrownBy(() -> Potencia.vatios(".")).isInstanceOf(NumberFormatException.class);
        assertThatThrownBy(() -> Potencia.vatios("1e2")).isInstanceOf(NumberFormatException.class);
        assertThatThrownBy(() -> Potencia.vatios("1,5")).isInstanceOf(NumberFormatException.class);
    }

    @Test
    void coincideConLaConversionConBigDecimalDelAcumulador() {
        Random rnd = new Random(7);
        for (int i = 0; i < 20_000; i++) {
            String kw = BigDecimal.valueOf(rnd.nextInt(30_000_000), 4 + rnd.nextInt(3)).toPlainString();
            assertThat(Potencia.vatios(kw)).as(kw).isEqualTo(Potencia.vatios(new BigDecimal(kw)));
            assertThat(Potencia.vatios(kw)).as(kw).isEqualTo(
                    new BigDecimal(kw).multiply(BigDecimal.valueOf(1000)).setScale(0, java.math.RoundingMode.HALF_UP).longValue());
        }
    }

    // ---- AcumuladorPotencia con vatios enteros ----------------------------------------------------------------

    @Test
    void agregarEnVatiosDaLoMismoQueAgregarLecturas() {
        var porLectura = new AcumuladorPotencia();
        var porVatios = new AcumuladorPotencia();
        YearMonth enero = YearMonth.of(2025, 1);
        for (String kw : new String[] {"0.818", "0.792", "0.561", "12.600"}) {
            porLectura.agregar(new Lectura("SM-1", "T-1", Instant.parse("2025-01-15T00:00:00Z"), new BigDecimal(kw),
                    BigDecimal.ZERO));
            porVatios.agregar("SM-1", "T-1", enero, Potencia.vatios(kw));
        }
        assertThat(porVatios.resultado()).isEqualTo(porLectura.resultado());
        var p = porVatios.resultado().get("SM-1").get(enero);
        assertThat(p.sumaPotenciaW()).isEqualTo(818 + 792 + 561 + 12_600);
        assertThat(p.lecturas()).isEqualTo(4);
        assertThat(p.transformadorId()).isEqualTo("T-1");
    }

    // ---- latitud y longitud ------------------------------------------------------------------------------------

    @Test
    void laTopologiaTraeLasCoordenadas() {
        var t = DatosDePrueba.topologia();
        assertThat(t.transformador("T-101").latitud()).isEqualTo(3.461236);
        assertThat(t.transformador("T-101").longitud()).isEqualTo(-76.511479);
        var sm = t.dispositivo("SM-0001").orElseThrow();
        assertThat(sm.latitud()).isEqualTo(3.461102);
        assertThat(sm.longitud()).isEqualTo(-76.511051);
        var macro = t.dispositivo("MACRO-T-101").orElseThrow();
        assertThat(macro.latitud()).isNull();
        assertThat(macro.longitud()).isNull();
        assertThat(t.transformadores()).allSatisfy(x -> assertThat(x.latitud()).isBetween(3.0, 4.0));
    }

    // ---- usuarios y operadores -------------------------------------------------------------------------------

    @Test
    void laCargaInicialTrae30OperadoresUnAdministradorYUnAnalista() {
        var operadores = CargadorUsuarios.operadores();
        var usuarios = CargadorUsuarios.usuarios();
        assertThat(operadores).hasSize(30);
        assertThat(operadores.get(0).operadorId()).isEqualTo("OP-01");
        assertThat(operadores.get(29).operadorId()).isEqualTo("OP-30");
        assertThat(usuarios).hasSize(32);
        assertThat(usuarios.stream().filter(u -> u.rol() == Rol.OPERADOR)).hasSize(30);
        assertThat(usuarios.stream().filter(u -> u.rol() == Rol.ADMINISTRADOR)).singleElement()
                .satisfies(u -> assertThat(u.usuarioId()).isEqualTo("admin"));
        assertThat(usuarios.stream().filter(u -> u.rol() == Rol.ANALISTA_PERDIDAS)).singleElement()
                .satisfies(u -> assertThat(u.usuarioId()).isEqualTo("analista"));
        assertThat(usuarios.stream().map(u -> u.usuarioId()).collect(Collectors.toSet())).hasSize(32);
        assertThat(usuarios).allSatisfy(u -> assertThat(u.clave()).isNotBlank());
    }

    @Test
    void cadaOperadorTieneUnUsuarioYSuCircuitoExiste() {
        var operadores = CargadorUsuarios.operadores();
        var ligados = new HashSet<String>();
        CargadorUsuarios.usuarios().stream().filter(u -> u.rol() == Rol.OPERADOR).forEach(u -> ligados.add(u.operadorId()));
        assertThat(ligados).isEqualTo(operadores.stream().map(o -> o.operadorId()).collect(Collectors.toSet()));
        var circuitos = DatosDePrueba.topologia().circuitos().stream().map(c -> c.id()).collect(Collectors.toSet());
        assertThat(operadores).allSatisfy(o -> assertThat(circuitos).contains(o.circuitoId()));
        // 8, 8, 7 y 7 operadores por circuito (ADR 0015)
        assertThat(operadores.stream().collect(Collectors.groupingBy(o -> o.circuitoId(), Collectors.counting())))
                .containsEntry("MT-01", 8L).containsEntry("MT-02", 8L).containsEntry("MT-03", 7L).containsEntry("MT-04", 7L);
    }
}
