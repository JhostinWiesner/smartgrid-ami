package co.edu.smartgrid.simulador;

import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.LoteDatagramas;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.comun.modelo.RespuestaLote;
import co.edu.smartgrid.comun.modelo.RespuestaReporte;
import co.edu.smartgrid.comun.topologia.Topologia;
import co.edu.smartgrid.distribuida.ice.IceHelper;
import co.edu.smartgrid.simulador.borde.AlmacenOutbox;
import co.edu.smartgrid.simulador.registro.RegistroEmitidos;
import co.edu.smartgrid.simulador.transporte.TransporteException;
import co.edu.smartgrid.simulador.transporte.TransporteIce;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.Current;
import com.zeroc.Ice.ObjectAdapter;
import com.zeroc.Ice.Util;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import smartgrid.telemetry.BatchResponse;
import smartgrid.telemetry.DatagramBatchDto;
import smartgrid.telemetry.DatagramResult;
import smartgrid.telemetry.FieldReportDto;
import smartgrid.telemetry.FieldReportResponse;
import smartgrid.telemetry.InvalidRequestException;
import smartgrid.telemetry.ServiceUnavailableException;
import smartgrid.telemetry.TelemetryIngestor;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TransporteIceTest {

    private static final Instant T0 = Instant.parse("2025-01-01T00:00:00Z");

    @Test
    void enviaLotesYReportesPorIceYTraduceErroresTransitoriosYPermanentes() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        TelemetryIngestor servant = new TelemetryIngestor() {
            @Override
            public BatchResponse submitDatagramBatch(DatagramBatchDto batch, Current current)
                    throws InvalidRequestException, ServiceUnavailableException {
                int n = calls.incrementAndGet();
                if (n == 1) {
                    throw new ServiceUnavailableException("kafka down");
                }
                if (batch.datagrams.length > 2) {
                    throw new InvalidRequestException("demasiados");
                }
                DatagramResult[] res = new DatagramResult[batch.datagrams.length];
                for (int i = 0; i < batch.datagrams.length; i++) {
                    res[i] = new DatagramResult(batch.datagrams[i].id, i == 0 ? "ACCEPTED" : "DUPLICATE", "");
                }
                return new BatchResponse(batch.batchId, res);
            }

            @Override
            public FieldReportResponse submitFieldReport(FieldReportDto report, Current current) {
                return new FieldReportResponse(report.id, "ACCEPTED", "");
            }
        };

        try (Communicator comm = IceHelper.initialize(Map.of("IngTest.Endpoints", "tcp -h 127.0.0.1 -p 0"))) {
            ObjectAdapter adapter = comm.createObjectAdapter("IngTest");
            adapter.add(servant, Util.stringToIdentity("TelemetryIngestor"));
            adapter.activate();
            String endpoint = adapter.getEndpoints()[0].toString();

            try (TransporteIce transporte = new TransporteIce("TelemetryIngestor:" + endpoint)) {
                UUID d1 = UUID.randomUUID();
                UUID d2 = UUID.randomUUID();
                LoteDatagramas lote = new LoteDatagramas(UUID.randomUUID(), T0, List.of(
                        new Datagrama(d1, "SM-0001", "T-101", T0, BigDecimal.valueOf(120),
                                BigDecimal.valueOf(0.5), BigDecimal.TEN, "NORMAL", T0),
                        new Datagrama(d2, "SM-0002", "T-101", T0, BigDecimal.valueOf(120),
                                BigDecimal.valueOf(0.5), BigDecimal.TEN, "NORMAL", T0)
                ));

                // 1. Fallo transitorio -> IOException para que Outbox reintente
                assertThatThrownBy(() -> transporte.enviarLote(lote)).isInstanceOf(IOException.class);

                // 2. Reintento exitoso
                RespuestaLote resp = transporte.enviarLote(lote);
                assertThat(resp.aceptados()).containsExactly(d1);
                assertThat(resp.duplicados()).containsExactly(d2);

                // 3. Reporte de campo
                ReporteCampo rep = new ReporteCampo(UUID.randomUUID(), "CUAD-03", "T-101", "SM-0002",
                        "FUSIBLE_PRIMARIO_FUNDIDO", T0, T0, null, null);
                RespuestaReporte repResp = transporte.enviarReporte(rep);
                assertThat(repResp.resultado()).isEqualTo("ACEPTADO");

                // 4. Error permanente (InvalidRequestException) -> TransporteException permanente
                LoteDatagramas invalido = new LoteDatagramas(UUID.randomUUID(), T0, List.of(
                        lote.datagramas().get(0), lote.datagramas().get(1),
                        new Datagrama(UUID.randomUUID(), "SM-0003", "T-101", T0, BigDecimal.valueOf(120),
                                BigDecimal.valueOf(0.5), BigDecimal.TEN, "NORMAL", T0)
                ));
                assertThatThrownBy(() -> transporte.enviarLote(invalido))
                        .isInstanceOf(TransporteException.class)
                        .matches(e -> ((TransporteException) e).permanente());
            }
        }
    }

    @Test
    void simuladorCompletoConTransporteIceEjecutaSinPerdidas(@TempDir Path tempDir) throws Exception {
        AtomicInteger recibidos = new AtomicInteger();
        TelemetryIngestor servant = new TelemetryIngestor() {
            @Override
            public BatchResponse submitDatagramBatch(DatagramBatchDto batch, Current current) {
                recibidos.addAndGet(batch.datagrams.length);
                DatagramResult[] res = new DatagramResult[batch.datagrams.length];
                for (int i = 0; i < batch.datagrams.length; i++) {
                    res[i] = new DatagramResult(batch.datagrams[i].id, "ACCEPTED", "");
                }
                return new BatchResponse(batch.batchId, res);
            }

            @Override
            public FieldReportResponse submitFieldReport(FieldReportDto report, Current current) {
                return new FieldReportResponse(report.id, "ACCEPTED", "");
            }
        };

        try (Communicator comm = IceHelper.initialize(Map.of("IngSim.Endpoints", "tcp -h 127.0.0.1 -p 0"))) {
            ObjectAdapter adapter = comm.createObjectAdapter("IngSim");
            adapter.add(servant, Util.stringToIdentity("TelemetryIngestor"));
            adapter.activate();
            String endpoint = adapter.getEndpoints()[0].toString();

            String dataDir = System.getProperty("data.dir", "data");
            Opciones o = Opciones.desdeArgs(
                    "--data=" + dataDir,
                    "--transporte=ice",
                    "--ice-proxy=TelemetryIngestor:" + endpoint,
                    "--duracion=60",
                    "--intervalo=30",
                    "--velocidad=0",
                    "--salida=" + tempDir
            );
            Topologia topologia = Topologia.cargar(o.data);
            try (TransporteIce transporte = new TransporteIce(o.iceProxy);
                 RegistroEmitidos registro = new RegistroEmitidos(o.archivoRegistro(), false)) {
                Simulador sim = new Simulador(o, topologia, CatalogoEventosCampo.porDefecto(),
                        transporte, AlmacenOutbox.enMemoria(), registro, Clock.systemUTC());
                Simulador.Resultado res = sim.ejecutar();
                assertThat(res.registro().aceptados()).isEqualTo(recibidos.get());
                assertThat(res.registro().sinConfirmar()).isZero();
                assertThat(recibidos.get()).isGreaterThan(0);
            }
        }
    }
}
