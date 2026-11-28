package co.edu.smartgrid.distribuida.cod;

import co.edu.smartgrid.comun.modelo.EstadoOperativo;
import co.edu.smartgrid.comun.topologia.Topologia;
import co.edu.smartgrid.distribuida.ice.IceHelper;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.Current;
import com.zeroc.Ice.ObjectAdapter;
import com.zeroc.Ice.Util;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import smartgrid.observer.ElementState;
import smartgrid.observer.MonitoringObserverPrx;
import smartgrid.observer.StatePublisher;
import smartgrid.observer.StateUpdate;

import java.net.ServerSocket;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * El COD se suscribe a todas las instancias de TelemetryProcessing, reintenta las que no responden y se vuelve a
 * registrar en las que se reiniciaron (con StatePublisher de mentira, sin Kafka ni base de datos).
 */
class CodSuscripcionVariasInstanciasTest {

    /** Instancia de TelemetryProcessing de mentira: guarda a quién notificar y devuelve un snapshot fijo. */
    static final class FalsaInstancia implements StatePublisher, AutoCloseable {
        final Map<String, MonitoringObserverPrx> observers = new ConcurrentHashMap<>();
        final ElementState[] snapshot;
        final int puerto;
        private final Communicator comm;

        FalsaInstancia(int puerto, ElementState... snapshot) {
            this.puerto = puerto;
            this.snapshot = snapshot;
            comm = IceHelper.initialize(Map.of("Falsa.Endpoints", "tcp -h 127.0.0.1 -p " + puerto));
            ObjectAdapter adapter = comm.createObjectAdapter("Falsa");
            adapter.add(this, Util.stringToIdentity("StatePublisher"));
            adapter.activate();
        }

        String proxy() {
            return "StatePublisher:tcp -h 127.0.0.1 -p " + puerto;
        }

        @Override
        public ElementState[] subscribe(String observerId, MonitoringObserverPrx observer, Current current) {
            observers.put(observerId, observer);
            return snapshot;
        }

        @Override
        public void unsubscribe(String observerId, Current current) {
            observers.remove(observerId);
        }

        void notificar(StateUpdate u) {
            observers.values().forEach(o -> o.notifyStateChange(u));
        }

        @Override
        public void close() {
            comm.destroy();
        }
    }

    private final List<AutoCloseable> aCerrar = new ArrayList<>();

    @AfterEach
    void cerrar() throws Exception {
        for (AutoCloseable c : aCerrar) {
            c.close();
        }
    }

    private static int puertoLibre() throws Exception {
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        }
    }

    private static ElementState es(String tipo, String id, String estado, String desde) {
        return new ElementState(tipo, id, estado, desde, "", "", "");
    }

    private CodIceClient cliente(CodNetworkState state, String proxies) {
        CodIceClient c = new CodIceClient(new MonitoringObserverI(state, new SseEmitterManager(state)), state, "cod-test",
                "tcp -h 127.0.0.1 -p 0", "", proxies);
        c.start();
        aCerrar.add(c::stop);
        return c;
    }

    @Test
    void seSuscribeATodasLasInstanciasYRecibeLosCambiosDeCadaUna() throws Exception {
        Topologia topologia = Topologia.cargar(Path.of(System.getProperty("smartgrid.data-dir", "data")));
        CodNetworkState state = new CodNetworkState(topologia);
        FalsaInstancia a = new FalsaInstancia(puertoLibre());
        FalsaInstancia b = new FalsaInstancia(puertoLibre());
        aCerrar.add(a);
        aCerrar.add(b);

        CodIceClient cliente = cliente(state, a.proxy() + "," + b.proxy());

        assertThat(cliente.instanciasSuscritas()).isEqualTo(2);
        assertThat(a.observers).containsKey("cod-test");
        assertThat(b.observers).containsKey("cod-test");

        a.notificar(new StateUpdate("T-101", "MT-01", new ElementState[] {es("TRANSFORMADOR", "T-101", "CORTE", "2025-01-01T00:00:30Z")}));
        b.notificar(new StateUpdate("T-201", "MT-02", new ElementState[] {es("TRANSFORMADOR", "T-201", "CORTE", "2025-01-01T00:00:31Z")}));
        assertThat(state.transformador("T-101").estado()).isEqualTo(EstadoOperativo.CORTE);
        assertThat(state.transformador("T-201").estado()).isEqualTo(EstadoOperativo.CORTE);
    }

    @Test
    void unaInstanciaQueNoRespondeSeRegistraSolaCuandoVuelveYPideElEstadoCompleto() throws Exception {
        Topologia topologia = Topologia.cargar(Path.of(System.getProperty("smartgrid.data-dir", "data")));
        CodNetworkState state = new CodNetworkState(topologia);
        FalsaInstancia a = new FalsaInstancia(puertoLibre());
        aCerrar.add(a);
        int puertoB = puertoLibre();
        String proxyB = "StatePublisher:tcp -h 127.0.0.1 -p " + puertoB;

        CodIceClient cliente = cliente(state, a.proxy() + "," + proxyB);
        assertThat(cliente.instanciasSuscritas()).isEqualTo(1);   // B todavía no está arriba

        // B arranca después, con un estado que ya tenía (vuelve de una caída)
        FalsaInstancia b = new FalsaInstancia(puertoB, es("TRANSFORMADOR", "T-301", "CORTE", "2025-01-01T00:00:10Z"));
        aCerrar.add(b);
        cliente.ensureSubscribed();   // lo que hace el @Scheduled periódicamente

        assertThat(cliente.instanciasSuscritas()).isEqualTo(2);
        assertThat(b.observers).containsKey("cod-test");
        assertThat(state.transformador("T-301").estado()).isEqualTo(EstadoOperativo.CORTE);   // snapshot completo
    }

    @Test
    void unaInstanciaReiniciadaQuePerdioLaSuscripcionSeRegistraDeNuevo() throws Exception {
        Topologia topologia = Topologia.cargar(Path.of(System.getProperty("smartgrid.data-dir", "data")));
        CodNetworkState state = new CodNetworkState(topologia);
        int puerto = puertoLibre();
        FalsaInstancia antes = new FalsaInstancia(puerto);
        CodIceClient cliente = cliente(state, antes.proxy());
        assertThat(antes.observers).containsKey("cod-test");

        antes.close();   // la instancia se cae y vuelve en el mismo endpoint, sin suscriptores
        FalsaInstancia despues = new FalsaInstancia(puerto);
        aCerrar.add(despues);
        assertThat(despues.observers).isEmpty();

        cliente.ensureSubscribed();
        assertThat(despues.observers).containsKey("cod-test");
    }
}
