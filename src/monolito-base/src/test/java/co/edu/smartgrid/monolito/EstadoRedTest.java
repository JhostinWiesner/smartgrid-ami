package co.edu.smartgrid.monolito;

import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.EstadoOperativo;
import co.edu.smartgrid.monolito.estado.CurrentStatusCache;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static co.edu.smartgrid.comun.modelo.EstadoOperativo.ADVERTENCIA;
import static co.edu.smartgrid.comun.modelo.EstadoOperativo.CORTE;
import static co.edu.smartgrid.comun.modelo.EstadoOperativo.NORMAL;
import static co.edu.smartgrid.comun.modelo.EstadoOperativo.SOSPECHA_FRAUDE;
import static co.edu.smartgrid.monolito.ApoyoRecepcion.dg;
import static co.edu.smartgrid.monolito.ApoyoRecepcion.enviar;
import static co.edu.smartgrid.monolito.ApoyoRecepcion.transformador101;
import static org.assertj.core.api.Assertions.assertThat;

/** Estado de dispositivos, transformadores y circuitos a través de la recepción (R4, ADR 0008). */
@AutoConfigureMockMvc
class EstadoRedTest extends PruebaConBd {

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper json;
    @Autowired
    CurrentStatusCache cache;

    @BeforeEach
    void limpiar() {
        limpiarOperacion();
    }

    private void enviarDg(Datagrama... ds) throws Exception {
        enviar(mvc, json, List.of(ds));
    }

    /** Estado persistido de un elemento; NORMAL si no tiene fila (el estado vigente solo se escribe al cambiar). */
    private EstadoOperativo enBd(String tipo, String id) {
        List<String> r = jdbc.queryForList("SELECT estado FROM operacion.estado_actual WHERE tipo_elemento = ? "
                + "AND elemento_id = ?", String.class, tipo, id);
        return r.isEmpty() ? NORMAL : EstadoOperativo.valueOf(r.get(0));
    }

    private void assertEstados(String dispositivo, String transformador, String circuito, EstadoOperativo dispEsperado,
                               EstadoOperativo trafoEsperado, EstadoOperativo circEsperado) {
        assertThat(enBd("DISPOSITIVO", dispositivo)).as("BD dispositivo").isEqualTo(dispEsperado);
        assertThat(enBd("TRANSFORMADOR", transformador)).as("BD transformador").isEqualTo(trafoEsperado);
        assertThat(enBd("CIRCUITO", circuito)).as("BD circuito").isEqualTo(circEsperado);
        assertThat(cache.estadoDispositivo(dispositivo)).as("caché dispositivo").isEqualTo(dispEsperado);
        assertThat(cache.transformador(transformador).estado()).as("caché transformador").isEqualTo(trafoEsperado);
        assertThat(cache.circuito(circuito).estado()).as("caché circuito").isEqualTo(circEsperado);
    }

    // ---- LAST_GASP: CORTE hasta restablecimiento ---------------------------------------------------------------

    @Test
    void unLastGaspPoneElDispositivoElTransformadorYSuCircuitoEnCorte() throws Exception {
        Datagrama lastGasp = dg("SM-0001", "T-101", 30, "LAST_GASP");
        enviarDg(lastGasp);

        assertEstados("SM-0001", "T-101", "MT-01", CORTE, CORTE, CORTE);
        assertThat(contar("operacion.estado_actual")).isEqualTo(3);
        // historial: un cambio por elemento, causado por el datagrama
        List<Map<String, Object>> cambios = jdbc.queryForList("SELECT * FROM operacion.cambio_estado ORDER BY cambio_id");
        assertThat(cambios).hasSize(3);
        assertThat(cambios).extracting(c -> c.get("tipo_elemento")).containsExactly("DISPOSITIVO", "TRANSFORMADOR", "CIRCUITO");
        assertThat(cambios).allSatisfy(c -> {
            assertThat(c.get("estado_anterior")).isEqualTo("NORMAL");
            assertThat(c.get("estado_nuevo")).isEqualTo("CORTE");
            assertThat(c.get("causa_id")).isEqualTo(lastGasp.id());
        });
        Map<String, Object> e = jdbc.queryForMap("SELECT * FROM operacion.evento WHERE evento_id = ?", lastGasp.id());
        assertThat(e.get("prioridad")).isEqualTo("Crítica");
        assertThat(e.get("categoria")).isEqualTo("TECNICO");
        assertThat(e.get("estado_resultante")).isEqualTo("CORTE");
    }

    @Test
    void elCorteTerminaCuandoElDispositivoVuelveATransmitir() throws Exception {
        enviarDg(dg("SM-0001", "T-101", 30, "LAST_GASP"));
        enviarDg(dg("SM-0001", "T-101", 120, "NORMAL"));
        assertEstados("SM-0001", "T-101", "MT-01", NORMAL, NORMAL, NORMAL);
        assertThat(contar("operacion.cambio_estado")).isEqualTo(6);     // 3 al caer y 3 al restablecer
    }

    @Test
    void elCircuitoSeguiraEnCorteMientrasOtroTransformadorSigaEnCorte() throws Exception {
        enviarDg(dg("SM-0001", "T-101", 30, "LAST_GASP"), dg("SM-0009", "T-102", 30, "LAST_GASP"));
        assertThat(cache.circuito("MT-01").estado()).isEqualTo(CORTE);
        enviarDg(dg("SM-0001", "T-101", 60, "NORMAL"));               // T-101 se restablece
        assertThat(cache.transformador("T-101").estado()).isEqualTo(NORMAL);
        assertThat(cache.transformador("T-102").estado()).isEqualTo(CORTE);
        assertThat(cache.circuito("MT-01").estado()).isEqualTo(CORTE);
        assertThat(enBd("CIRCUITO", "MT-01")).isEqualTo(CORTE);
        enviarDg(dg("SM-0009", "T-102", 90, "NORMAL"));                // T-102 también
        assertThat(cache.circuito("MT-01").estado()).isEqualTo(NORMAL);
        assertThat(enBd("CIRCUITO", "MT-01")).isEqualTo(NORMAL);
    }

    @Test
    void elEstadoDeUnTransformadorEsElMasSeveroDeSusDispositivos() throws Exception {
        enviarDg(dg("SM-0001", "T-101", 30, "VOLTAGE_SAG"), dg("SM-0002", "T-101", 30, "TAMPER_ALARM"));
        assertThat(cache.transformador("T-101").estado()).isEqualTo(SOSPECHA_FRAUDE);
        enviarDg(dg("SM-0003", "T-101", 60, "LAST_GASP"));
        assertThat(cache.transformador("T-101").estado()).isEqualTo(CORTE);
        enviarDg(dg("SM-0003", "T-101", 90, "NORMAL"));
        assertThat(cache.transformador("T-101").estado()).isEqualTo(SOSPECHA_FRAUDE);   // sigue el fraude de SM-0002
    }

    // ---- retención ---------------------------------------------------------------------------------------------

    @Test
    void unTamperSeguidoDeNormalDejaSospechaDeFraude() throws Exception {
        enviarDg(dg("SM-0002", "T-101", 30, "TAMPER_ALARM"));
        enviarDg(dg("SM-0002", "T-101", 60, "NORMAL"));
        enviarDg(dg("SM-0002", "T-101", 90, "NORMAL"));
        assertEstados("SM-0002", "T-101", "MT-01", SOSPECHA_FRAUDE, SOSPECHA_FRAUDE, SOSPECHA_FRAUDE);
        assertThat(jdbc.queryForObject("SELECT estado_persistente FROM operacion.estado_actual "
                + "WHERE tipo_elemento = 'DISPOSITIVO' AND elemento_id = 'SM-0002'", String.class))
                .isEqualTo("SOSPECHA_FRAUDE");
    }

    @Test
    void unVoltageSagSeguidoDeNormalVuelveANormal() throws Exception {
        enviarDg(dg("SM-0001", "T-101", 30, "VOLTAGE_SAG"));
        assertEstados("SM-0001", "T-101", "MT-01", ADVERTENCIA, ADVERTENCIA, ADVERTENCIA);
        enviarDg(dg("SM-0001", "T-101", 60, "NORMAL"));
        assertEstados("SM-0001", "T-101", "MT-01", NORMAL, NORMAL, NORMAL);
    }

    @Test
    void elCorteConFraudePreviQuedaEnFraudeAlRestablecerse() throws Exception {
        enviarDg(dg("SM-0001", "T-101", 30, "TAMPER_ALARM"));
        enviarDg(dg("SM-0001", "T-101", 60, "LAST_GASP"));
        assertThat(cache.estadoDispositivo("SM-0001")).isEqualTo(CORTE);
        enviarDg(dg("SM-0001", "T-101", 90, "NORMAL"));
        assertThat(cache.estadoDispositivo("SM-0001")).isEqualTo(SOSPECHA_FRAUDE);
        assertThat(enBd("DISPOSITIVO", "SM-0001")).isEqualTo(SOSPECHA_FRAUDE);
    }

    @Test
    void unDatagramaAntiguoQueLlegaTardeNoPisaElEstadoMasNuevo() throws Exception {
        enviarDg(dg("SM-0001", "T-101", 100, "NORMAL"));
        enviarDg(dg("SM-0001", "T-101", 50, "LAST_GASP"));               // medido antes del último NORMAL
        assertEstados("SM-0001", "T-101", "MT-01", NORMAL, NORMAL, NORMAL);
        assertThat(contar("operacion.estado_actual")).isZero();
        assertThat(contar("operacion.evento")).isEqualTo(1);          // el evento sí queda registrado
    }

    @Test
    void variosDatagramasDelMismoDispositivoEnUnLoteSeAplicanEnOrdenDeMedicion() throws Exception {
        enviarDg(dg("SM-0001", "T-101", 90, "NORMAL"), dg("SM-0001", "T-101", 30, "LAST_GASP"));  // llegan desordenados
        assertEstados("SM-0001", "T-101", "MT-01", NORMAL, NORMAL, NORMAL);
        // el historial del dispositivo registra la caída y el restablecimiento
        assertThat(jdbc.queryForList("SELECT estado_nuevo FROM operacion.cambio_estado WHERE tipo_elemento = 'DISPOSITIVO' "
                + "ORDER BY cambio_id", String.class)).containsExactly("CORTE", "NORMAL");
    }

    // ---- sintéticos ---------------------------------------------------------------------------------------------

    @Test
    void unLastGaspDeUnSinteticoCambiaElEstadoIgualQueUnoReal() throws Exception {
        enviarDg(dg("SYN-T-101-0001", "T-101", 30, "LAST_GASP"));
        assertEstados("SYN-T-101-0001", "T-101", "MT-01", CORTE, CORTE, CORTE);
        enviarDg(dg("SYN-T-101-0001", "T-101", 60, "NORMAL"));
        assertEstados("SYN-T-101-0001", "T-101", "MT-01", NORMAL, NORMAL, NORMAL);
    }

    @Test
    void losSinteticosEnNormalNoCambianElMapaNiEscribenEstado() throws Exception {
        List<Datagrama> lote = new ArrayList<>(transformador101(30));
        for (int i = 1; i <= 50; i++) {
            lote.add(dg("SYN-T-101-" + String.format("%04d", i), "T-101", 30));
        }
        enviar(mvc, json, lote);
        assertThat(contar("operacion.lectura")).isEqualTo(59);
        assertThat(contar("operacion.estado_actual")).isZero();
        assertThat(contar("operacion.cambio_estado")).isZero();
        assertThat(cache.transformador("T-101").estado()).isEqualTo(NORMAL);
    }

    // ---- reinicio y consistencia -----------------------------------------------------------------------------------

    @Test
    void trasUnReinicioLaCacheSeReconstruyeDeLaBaseConLasDosCapas() throws Exception {
        enviarDg(dg("SM-0001", "T-101", 30, "TAMPER_ALARM"));
        enviarDg(dg("SM-0001", "T-101", 60, "LAST_GASP"));              // CORTE sobre sospecha persistente
        enviarDg(dg("SM-0002", "T-101", 30, "VOLTAGE_SAG"));
        enviarDg(dg("SM-0009", "T-102", 30, "LAST_GASP"));
        var antes = instantanea();
        cache.cargar();                                              // «reinicio»: se vuelve a leer de la base
        assertThat(instantanea()).isEqualTo(antes);
        // y sigue funcionando con la lógica de retención: el restablecimiento deja el fraude persistente
        enviarDg(dg("SM-0001", "T-101", 90, "NORMAL"));
        assertThat(cache.estadoDispositivo("SM-0001")).isEqualTo(SOSPECHA_FRAUDE);
        assertThat(cache.transformador("T-101").estado()).isEqualTo(SOSPECHA_FRAUDE);
        assertThat(cache.circuito("MT-01").estado()).isEqualTo(CORTE);   // T-102 sigue en corte
    }

    private Map<String, EstadoOperativo> instantanea() {
        Map<String, EstadoOperativo> m = new java.util.TreeMap<>();
        for (String d : List.of("SM-0001", "SM-0002", "SM-0009", "SM-0003")) {
            m.put("D:" + d, cache.estadoDispositivo(d));
        }
        for (String t : List.of("T-101", "T-102", "T-103")) {
            m.put("T:" + t, cache.transformador(t).estado());
        }
        m.put("C:MT-01", cache.circuito("MT-01").estado());
        m.put("C:MT-02", cache.circuito("MT-02").estado());
        return m;
    }

    @Test
    void lotesConcurrentesDelMismoCircuitoDejanLaCacheYLaBaseCoherentes() throws Exception {
        String[][] dispositivos = {{"SM-0001", "T-101"}, {"SM-0009", "T-102"}, {"SM-0017", "T-103"}, {"SM-0025", "T-104"}};
        ExecutorService pool = Executors.newFixedThreadPool(dispositivos.length);
        List<Future<?>> tareas = new ArrayList<>();
        for (String[] par : dispositivos) {
            tareas.add(pool.submit(() -> {
                try {
                    for (int ciclo = 0; ciclo < 15; ciclo++) {
                        enviar(mvc, json, UUID.randomUUID(), List.of(dg(par[0], par[1], 100 + ciclo * 60, "LAST_GASP")));
                        enviar(mvc, json, UUID.randomUUID(), List.of(dg(par[0], par[1], 130 + ciclo * 60, "NORMAL")));
                    }
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }));
        }
        for (Future<?> f : tareas) {
            f.get(120, TimeUnit.SECONDS);
        }
        pool.shutdown();
        // todos terminaron restablecidos
        for (String[] par : dispositivos) {
            assertThat(cache.estadoDispositivo(par[0])).isEqualTo(NORMAL);
            assertThat(cache.transformador(par[1]).estado()).isEqualTo(NORMAL);
        }
        assertThat(cache.circuito("MT-01").estado()).isEqualTo(NORMAL);
        assertThat(enBd("CIRCUITO", "MT-01")).isEqualTo(NORMAL);
        // cada caída y restablecimiento quedó en el historial de forma consistente: pares CORTE/NORMAL por elemento
        for (String tipoElemento : List.of("DISPOSITIVO", "TRANSFORMADOR")) {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM operacion.cambio_estado WHERE tipo_elemento = ? "
                    + "AND estado_nuevo = 'CORTE'", Long.class, tipoElemento)).isEqualTo(60);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM operacion.cambio_estado WHERE tipo_elemento = ? "
                    + "AND estado_nuevo = 'NORMAL'", Long.class, tipoElemento)).isEqualTo(60);
        }
        // el circuito cambia solo cuando cambia el conjunto: nunca más restablecimientos que caídas
        long caidas = jdbc.queryForObject("SELECT count(*) FROM operacion.cambio_estado WHERE tipo_elemento = 'CIRCUITO' "
                + "AND estado_nuevo = 'CORTE'", Long.class);
        long restablecimientos = jdbc.queryForObject("SELECT count(*) FROM operacion.cambio_estado WHERE tipo_elemento = "
                + "'CIRCUITO' AND estado_nuevo = 'NORMAL'", Long.class);
        assertThat(caidas).isEqualTo(restablecimientos).isBetween(1L, 60L);
        // y un último corte deja la caché y la base de acuerdo en todos los niveles
        enviarDg(dg("SM-0001", "T-101", 5000, "LAST_GASP"));
        assertEstados("SM-0001", "T-101", "MT-01", CORTE, CORTE, CORTE);
        assertThat(cache.transformador("T-102").estado()).isEqualTo(NORMAL);
    }
}
