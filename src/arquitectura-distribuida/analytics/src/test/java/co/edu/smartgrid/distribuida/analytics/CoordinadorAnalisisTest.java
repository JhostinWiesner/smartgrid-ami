package co.edu.smartgrid.distribuida.analytics;

import co.edu.smartgrid.comun.energia.PotenciaMensual;
import co.edu.smartgrid.distribuida.analytics.CoordinadorAnalisis.Asignacion;
import co.edu.smartgrid.distribuida.analytics.CoordinadorAnalisis.Recepcion;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CoordinadorAnalisisTest {

    private static final String EJ = "ej-1";

    /** Reloj que se mueve a mano. */
    private static final class RelojManual extends Clock {
        Instant ahora = Instant.parse("2025-01-01T00:00:00Z");

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return ahora;
        }

        void avanzar(Duration d) {
            ahora = ahora.plus(d);
        }
    }

    private final RelojManual reloj = new RelojManual();
    private final CoordinadorAnalisis c = new CoordinadorAnalisis(EJ, Duration.ofSeconds(120), 3, reloj);

    private static List<PotenciaMensual> sumas(int mes) {
        return List.of(new PotenciaMensual("SM-0001", "T-101", YearMonth.of(2025, mes), 1000L * mes, 10),
                new PotenciaMensual("MACRO-T-101", "T-101", YearMonth.of(2025, mes), 1100L * mes, 10));
    }

    private void entregar(Asignacion a, String worker) {
        c.recibir(a.taskId(), EJ, worker, sumas(a.mes()), 20);
    }

    @Test
    void generaUnaTareaPorMesDelAnio() {
        assertThat(c.totalTareas()).isEqualTo(12);
        List<Integer> meses = new ArrayList<>();
        Optional<Asignacion> a;
        while ((a = c.siguiente("w1")).isPresent()) {
            meses.add(a.get().mes());
        }
        assertThat(meses).containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12);
    }

    @Test
    void sinTareasPendientesNoEntregaNadaPeroElAnalisisSigueActivo() {
        for (int i = 0; i < 12; i++) {
            c.siguiente("w1");
        }
        assertThat(c.siguiente("w2")).isEmpty();
        assertThat(c.completo()).isFalse();
    }

    @Test
    void unaTareaSinResultadoTrasElPlazoVuelveALaCola() {
        Asignacion primera = c.siguiente("w1").orElseThrow();
        for (int i = 0; i < 11; i++) {
            c.siguiente("w1");
        }
        assertThat(c.siguiente("w2")).isEmpty();
        reloj.avanzar(Duration.ofSeconds(121));
        Asignacion reasignada = c.siguiente("w2").orElseThrow();
        assertThat(reasignada.taskId()).isEqualTo(primera.taskId());
    }

    @Test
    void unaTareaDentroDelPlazoNoSeReasigna() {
        for (int i = 0; i < 12; i++) {
            c.siguiente("w1");
        }
        reloj.avanzar(Duration.ofSeconds(60));
        assertThat(c.siguiente("w2")).isEmpty();
    }

    @Test
    void unResultadoRepetidoSeIgnora() {
        Asignacion a = c.siguiente("w1").orElseThrow();
        assertThat(c.recibir(a.taskId(), EJ, "w1", sumas(a.mes()), 20)).isEqualTo(Recepcion.ACEPTADO);
        assertThat(c.recibir(a.taskId(), EJ, "w1", sumas(a.mes()), 20)).isEqualTo(Recepcion.DUPLICADO);
        assertThat(c.lecturas()).isEqualTo(20);
    }

    @Test
    void elResultadoDeUnWorkerLentoDespuesDeLaReasignacionNoSeCuentaDosVeces() {
        Asignacion a = c.siguiente("w1").orElseThrow();
        reloj.avanzar(Duration.ofSeconds(121));
        Asignacion otra = c.siguiente("w2").orElseThrow();
        assertThat(otra.taskId()).isEqualTo(a.taskId());
        assertThat(c.recibir(a.taskId(), EJ, "w2", sumas(a.mes()), 20)).isEqualTo(Recepcion.ACEPTADO);
        assertThat(c.recibir(a.taskId(), EJ, "w1", sumas(a.mes()), 20)).isEqualTo(Recepcion.DUPLICADO);
        assertThat(c.lecturas()).isEqualTo(20);
    }

    @Test
    void completaCuandoLlegaronLosDoceYUneLosParciales() {
        for (int i = 0; i < 12; i++) {
            Asignacion a = c.siguiente(i % 2 == 0 ? "w1" : "w2").orElseThrow();
            assertThat(c.completo()).isFalse();
            entregar(a, i % 2 == 0 ? "w1" : "w2");
        }
        assertThat(c.completo()).isTrue();
        assertThat(c.lecturas()).isEqualTo(240);
        assertThat(c.trabajadoresQueEntregaron()).isEqualTo(2);
        var potencia = c.potencia();
        assertThat(potencia).containsOnlyKeys("SM-0001", "MACRO-T-101");
        assertThat(potencia.get("SM-0001")).hasSize(12);
        assertThat(potencia.get("SM-0001").get(YearMonth.of(2025, 7)).sumaPotenciaW()).isEqualTo(7000L);
    }

    @Test
    void rechazaUnResultadoDeOtraEjecucionDeUnaTareaInexistenteODeOtroMes() {
        Asignacion a = c.siguiente("w1").orElseThrow();
        assertThatThrownBy(() -> c.recibir(a.taskId(), "otra", "w1", sumas(a.mes()), 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> c.recibir("M99", EJ, "w1", sumas(a.mes()), 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> c.recibir(a.taskId(), EJ, "w1", sumas(a.mes() + 1), 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("mes");
    }

    @Test
    void unaTareaQueFallaVuelveALaColaYTrasTresIntentosFallaElAnalisis() {
        Asignacion a = c.siguiente("w1").orElseThrow();
        c.fallo(a.taskId(), EJ, "w1", "base caída");
        assertThat(c.fallida()).isFalse();
        Asignacion de_nuevo = c.siguiente("w1").orElseThrow();
        assertThat(de_nuevo.taskId()).isEqualTo(a.taskId());
        c.fallo(a.taskId(), EJ, "w1", "base caída");
        c.siguiente("w1");
        c.fallo(a.taskId(), EJ, "w1", "base caída");
        assertThat(c.fallida()).isTrue();
        assertThat(c.motivoFallo()).contains(a.taskId()).contains("base caída");
        assertThat(c.siguiente("w2")).isEmpty();
    }

    @Test
    void registraWorkersSinRepetir() {
        c.registrar("w1");
        c.registrar("w1");
        c.registrar("w2");
        assertThat(c.workersRegistrados()).isEqualTo(2);
    }
}
