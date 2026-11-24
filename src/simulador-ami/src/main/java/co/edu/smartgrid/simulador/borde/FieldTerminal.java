package co.edu.smartgrid.simulador.borde;

import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.comun.topologia.Topologia;
import co.edu.smartgrid.simulador.registro.RegistroEmitidos;
import co.edu.smartgrid.simulador.transporte.Transporte;

import java.time.Clock;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.BooleanSupplier;

/**
 * Nodo de borde FieldTerminal: el terminal de campo de una cuadrilla (CUAD-01 a CUAD-05). Es un dispositivo
 * emisor del diagrama de despliegue, como el Macrometer: tiene su propia {@link MaintenanceApp} y su propio
 * {@link Outbox} de reportes ({@code outbox/terminal/CUAD-0x/}). Su conexión es independiente de la de los
 * macromedidores: un corte del terminal no afecta a los demás terminales ni a los macromedidores, y viceversa.
 */
public final class FieldTerminal {

    private final String cuadrillaId;
    private final Outbox<ReporteCampo> outbox;
    private final MaintenanceApp maintenanceApp;

    /** @param sinRed true mientras este terminal está sin conexión (corte de red simulado) */
    public FieldTerminal(String cuadrillaId, Outbox<ReporteCampo> outbox, Transporte transporte,
                         CatalogoEventosCampo catalogo, Topologia topologia, BooleanSupplier sinRed,
                         ScheduledExecutorService ejecutor, RegistroEmitidos registro, PoliticaReintento politica,
                         Clock reloj, long semilla, String corrida) {
        this.cuadrillaId = cuadrillaId;
        this.outbox = outbox;
        this.maintenanceApp = new MaintenanceApp(cuadrillaId, outbox, transporte, catalogo, topologia, sinRed,
                ejecutor, registro, politica, reloj, semilla, corrida);
    }

    public String cuadrillaId() {
        return cuadrillaId;
    }

    public MaintenanceApp maintenanceApp() {
        return maintenanceApp;
    }

    public Outbox<ReporteCampo> outbox() {
        return outbox;
    }

    /** Reportes sin confirmar en el outbox de este terminal. */
    public int pendientes() {
        return maintenanceApp.pendientes();
    }

    /** Al reiniciar, el terminal retoma los pendientes de su propio directorio. */
    public void reanudarPendientes() {
        maintenanceApp.reanudarPendientes();
    }
}
