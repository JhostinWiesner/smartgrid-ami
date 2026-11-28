package co.edu.smartgrid.distribuida.worker;

import co.edu.smartgrid.comun.energia.PotenciaMensual;
import co.edu.smartgrid.distribuida.worker.CoordinadorRemoto.Tarea;
import co.edu.smartgrid.distribuida.worker.LectorParticion.Parcial;
import org.junit.jupiter.api.Test;

import java.time.YearMonth;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class WorkerTest {

    /** Coordinador falso: entrega las tareas en orden y guarda lo que recibe. */
    private static class Falso implements CoordinadorRemoto {
        final Deque<Tarea> pendientes = new ArrayDeque<>();
        final List<String> entregadas = new CopyOnWriteArrayList<>();
        final List<String> fallos = new CopyOnWriteArrayList<>();
        final AtomicInteger registros = new AtomicInteger();
        final AtomicInteger fallosDeRegistro = new AtomicInteger();
        final AtomicInteger fallosDeEntrega = new AtomicInteger();

        @Override
        public void registrar(String workerId) {
            if (fallosDeRegistro.getAndDecrement() > 0) {
                throw new IllegalStateException("coordinador caído");
            }
            registros.incrementAndGet();
        }

        @Override
        public synchronized Tarea siguiente(String workerId) {
            Tarea t = pendientes.poll();
            return t != null ? t : new Tarea(false, true, "", "", 0);
        }

        @Override
        public void entregar(String taskId, String ejecucionId, String workerId, List<PotenciaMensual> sumas, long filas) {
            if (fallosDeEntrega.getAndDecrement() > 0) {
                throw new IllegalStateException("red caída");
            }
            entregadas.add(taskId + ":" + sumas.size() + ":" + filas);
        }

        @Override
        public void informarFallo(String taskId, String ejecucionId, String workerId, String razon) {
            fallos.add(taskId + ":" + razon);
        }
    }

    private static Tarea tarea(int mes) {
        return new Tarea(true, true, String.format("M%02d", mes), "ej", mes);
    }

    private static LectorParticion lectorDe(int filasPorMes) {
        return mes -> new Parcial(List.of(new PotenciaMensual("SM-0001", "T-101", YearMonth.of(2025, mes), 5, filasPorMes)),
                filasPorMes);
    }

    private static void correrHasta(Worker w, java.util.function.BooleanSupplier condicion) throws Exception {
        Thread hilo = new Thread(w);
        hilo.start();
        long limite = System.currentTimeMillis() + 5000;
        while (!condicion.getAsBoolean() && System.currentTimeMillis() < limite) {
            Thread.sleep(10);
        }
        w.detener();
        hilo.join(2000);
    }

    @Test
    void registraYProcesaLasTareasEnOrdenDevolviendoLoQueLeyo() throws Exception {
        Falso c = new Falso();
        c.pendientes.add(tarea(1));
        c.pendientes.add(tarea(2));
        Worker w = new Worker("w1", c, lectorDe(7), 5);

        correrHasta(w, () -> c.entregadas.size() == 2);

        assertThat(c.registros.get()).isEqualTo(1);
        assertThat(c.entregadas).containsExactly("M01:1:7", "M02:1:7");
        assertThat(w.tareasCompletadas()).isEqualTo(2);
    }

    @Test
    void siFallaLaLecturaInformaElFalloYSigueConLaSiguiente() throws Exception {
        Falso c = new Falso();
        c.pendientes.add(tarea(1));
        c.pendientes.add(tarea(2));
        LectorParticion lector = mes -> {
            if (mes == 1) {
                throw new java.sql.SQLException("base caída");
            }
            return new Parcial(new ArrayList<>(), 3);
        };
        Worker w = new Worker("w1", c, lector, 5);

        correrHasta(w, () -> c.entregadas.size() == 1);

        assertThat(c.fallos).hasSize(1);
        assertThat(c.fallos.get(0)).startsWith("M01:").contains("base caída");
        assertThat(c.entregadas).containsExactly("M02:0:3");
    }

    @Test
    void reintentaRegistrarseHastaQueElCoordinadorResponde() throws Exception {
        Falso c = new Falso();
        c.fallosDeRegistro.set(3);
        c.pendientes.add(tarea(5));
        Worker w = new Worker("w1", c, lectorDe(1), 5);

        correrHasta(w, () -> c.entregadas.size() == 1);

        assertThat(c.registros.get()).isEqualTo(1);
        assertThat(c.entregadas).containsExactly("M05:1:1");
    }

    @Test
    void siLaEntregaFallaPorLaRedLaReintentaConElMismoResultado() throws Exception {
        Falso c = new Falso();
        c.fallosDeEntrega.set(2);
        c.pendientes.add(tarea(9));
        Worker w = new Worker("w1", c, lectorDe(4), 5);

        correrHasta(w, () -> c.entregadas.size() == 1);

        assertThat(c.entregadas).containsExactly("M09:1:4");
        assertThat(c.fallos).isEmpty();
    }

    @Test
    void unResultadoRechazadoPorElCoordinadorNoSeReintenta() throws Exception {
        AtomicInteger intentos = new AtomicInteger();
        Falso c = new Falso() {
            @Override
            public void entregar(String taskId, String ejecucionId, String workerId, List<PotenciaMensual> sumas, long filas) {
                intentos.incrementAndGet();
                throw new IllegalArgumentException("mes distinto");
            }
        };
        c.pendientes.add(tarea(3));
        Worker w = new Worker("w1", c, lectorDe(1), 5);

        correrHasta(w, () -> intentos.get() >= 1);
        Thread.sleep(50);

        assertThat(intentos.get()).isEqualTo(1);
        assertThat(w.tareasCompletadas()).isZero();
    }
}
