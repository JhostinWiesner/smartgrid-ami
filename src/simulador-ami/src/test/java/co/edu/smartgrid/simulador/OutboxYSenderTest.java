package co.edu.smartgrid.simulador;

import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.LoteDatagramas;
import co.edu.smartgrid.simulador.borde.Macrometer;
import co.edu.smartgrid.simulador.borde.Outbox;
import co.edu.smartgrid.simulador.borde.OutboxArchivo;
import co.edu.smartgrid.simulador.borde.OutboxMemoria;
import co.edu.smartgrid.simulador.borde.TipoMensaje;
import co.edu.smartgrid.simulador.borde.PoliticaReintento;
import co.edu.smartgrid.simulador.borde.TelemetrySender;
import co.edu.smartgrid.simulador.escenario.Escenario;
import co.edu.smartgrid.simulador.registro.RegistroEmitidos;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;

class OutboxYSenderTest {

    private static final Instant T0 = Instant.parse("2025-01-01T00:00:00Z");

    @TempDir
    Path tmp;

    private ScheduledThreadPoolExecutor ejecutor;
    private RegistroEmitidos registro;

    @BeforeEach
    void preparar() {
        ejecutor = new ScheduledThreadPoolExecutor(2);
        registro = new RegistroEmitidos(tmp.resolve("registro.csv"), false);
    }

    @AfterEach
    void limpiar() {
        ejecutor.shutdownNow();
        registro.close();
    }

    private List<Datagrama> lecturas(int ticks) {
        Macrometer m = Datos.macrometer("T-101", 42, 0, 1);
        return m.concentrar(ticks, T0, 30, Escenario.vacio(), 0);
    }

    private TelemetrySender sender(Outbox<LoteDatagramas> outbox, TransporteDePrueba t, BooleanSupplier sinRed, int lote) {
        return new TelemetrySender("T-101", 42, "corrida-test", lote, outbox, t, sinRed, ejecutor, registro,
                new PoliticaReintento(5, 20), Clock.systemUTC(), new AtomicLong());
    }

    private static OutboxArchivo<LoteDatagramas> lotes(Path dir) {
        return new OutboxArchivo<>(dir, TipoMensaje.LOTE);
    }

    private static void esperar(java.util.function.BooleanSupplier condicion) throws InterruptedException {
        for (int i = 0; i < 400 && !condicion.getAsBoolean(); i++) {
            Thread.sleep(10);
        }
        assertThat(condicion.getAsBoolean()).as("condición alcanzada a tiempo").isTrue();
    }

    @Test
    void outboxArchivoPersisteSobreviveAUnReinicioYMarkAckBorra() {
        LoteDatagramas lote = new LoteDatagramas(java.util.UUID.randomUUID(), T0, lecturas(0));
        OutboxArchivo<LoteDatagramas> a = lotes(tmp.resolve("outbox"));
        a.persistBatch(lote);
        assertThat(a.pendientes()).isEqualTo(1);

        OutboxArchivo<LoteDatagramas> reiniciado = lotes(tmp.resolve("outbox"));   // nuevo proceso
        assertThat(reiniciado.pendientes()).isEqualTo(1);
        List<LoteDatagramas> pendientes = reiniciado.fetchPending();
        assertThat(pendientes).hasSize(1);
        assertThat(pendientes.get(0)).usingRecursiveComparison().isEqualTo(lote);

        reiniciado.markAck(lote.loteId());
        assertThat(reiniciado.pendientes()).isZero();
        assertThat(reiniciado.fetchPending()).isEmpty();
        assertThat(lotes(tmp.resolve("outbox")).pendientes()).isZero();
    }

    @Test
    void reintentaConBackoffHastaRecibirConfirmacion() throws Exception {
        OutboxMemoria<LoteDatagramas> outbox = new OutboxMemoria<>(TipoMensaje.LOTE);
        TransporteDePrueba transporte = new TransporteDePrueba(3);   // falla 3 veces
        sender(outbox, transporte, () -> false, 1000).enviar(0, lecturas(0));
        esperar(() -> outbox.pendientes() == 0);
        assertThat(transporte.llamadas.get()).isEqualTo(4);
        assertThat(transporte.lotes).hasSize(1);
        registro.close();
        String csv = Files.readString(tmp.resolve("registro.csv"));
        assertThat(csv).contains(",4,ACEPTADO");     // intentos = 4
    }

    @Test
    void corteDeRedConservaElLoteEnElOutboxYLoEntregaAlRestablecerse() throws Exception {
        OutboxMemoria<LoteDatagramas> outbox = new OutboxMemoria<>(TipoMensaje.LOTE);
        TransporteDePrueba transporte = new TransporteDePrueba();
        AtomicBoolean sinRed = new AtomicBoolean(true);
        sender(outbox, transporte, sinRed::get, 1000).enviar(0, lecturas(0));
        Thread.sleep(100);
        assertThat(outbox.pendientes()).isEqualTo(1);
        assertThat(transporte.lotes).isEmpty();       // nada llegó mientras no había red
        sinRed.set(false);
        esperar(() -> outbox.pendientes() == 0);
        assertThat(transporte.lotes).hasSize(1);
    }

    @Test
    void fragmentaElLoteSiSuperaElTamanoMaximo() throws Exception {
        OutboxMemoria<LoteDatagramas> outbox = new OutboxMemoria<>(TipoMensaje.LOTE);
        TransporteDePrueba transporte = new TransporteDePrueba();
        var lotes = sender(outbox, transporte, () -> false, 4).enviar(0, lecturas(0));   // 9 datagramas
        assertThat(lotes).extracting(l -> l.datagramas().size()).containsExactly(4, 4, 1);
        esperar(() -> outbox.pendientes() == 0);
        assertThat(transporte.datagramas()).hasSize(9);
    }

    @Test
    void unReinicioRetomaLosLotesPendientesDelOutbox() throws Exception {
        Path dir = tmp.resolve("outbox");
        TransporteDePrueba nunca = new TransporteDePrueba(Integer.MAX_VALUE);
        OutboxArchivo<LoteDatagramas> antes = lotes(dir);
        sender(antes, nunca, () -> true, 1000).enviar(0, lecturas(0));     // proceso 1: no logra enviar
        ejecutor.shutdownNow();
        assertThat(lotes(dir).pendientes()).isEqualTo(1);

        ejecutor = new ScheduledThreadPoolExecutor(2);                      // proceso 2
        OutboxArchivo<LoteDatagramas> despues = lotes(dir);
        TransporteDePrueba bien = new TransporteDePrueba();
        TelemetrySender s = sender(despues, bien, () -> false, 1000);
        s.reanudarPendientes();
        esperar(() -> despues.pendientes() == 0);
        assertThat(bien.datagramas()).hasSize(9);
    }
}
