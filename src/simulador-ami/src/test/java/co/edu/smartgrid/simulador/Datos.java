package co.edu.smartgrid.simulador;

import co.edu.smartgrid.comun.modelo.Transformador;
import co.edu.smartgrid.comun.topologia.DispositivoSintetico;
import co.edu.smartgrid.comun.topologia.Topologia;
import co.edu.smartgrid.simulador.borde.Macrometer;
import co.edu.smartgrid.simulador.borde.SmartMeter;

import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

/** Utilidades de prueba: topología real y nodos de borde de un transformador. */
final class Datos {

    static final Path DATA = Path.of(System.getProperty("data.dir", "../../data"));
    private static Topologia topologia;

    private Datos() { }

    static synchronized Topologia topologia() {
        if (topologia == null) {
            topologia = Topologia.cargar(DATA);
        }
        return topologia;
    }

    static Macrometer macrometer(String transformadorId, long semilla, double fraude, int k) {
        Topologia topo = topologia();
        Transformador t = topo.transformador(transformadorId);
        List<SmartMeter> reales = new ArrayList<>();
        for (String id : t.medidorIds()) {
            reales.add(new SmartMeter(id, t.id(), t.circuitoId(), topo.dispositivo(id).orElseThrow().tipoUsuario(),
                    false, semilla, fraude));
        }
        List<SmartMeter> sinteticos = new ArrayList<>();
        for (int n = 1; n <= 9 * (k - 1); n++) {   // 9 dispositivos por transformador => 720 x k en total
            SmartMeter base = reales.get((n - 1) % reales.size());
            sinteticos.add(new SmartMeter(DispositivoSintetico.id(t.id(), n), t.id(), t.circuitoId(),
                    topo.dispositivo(base.id()).orElseThrow().tipoUsuario(), true, semilla, 0.0));
        }
        return new Macrometer(t.macromedidorId(), t.id(), t.circuitoId(), reales, sinteticos, 0.033, semilla,
                "corrida-test", Clock.systemUTC());
    }
}
