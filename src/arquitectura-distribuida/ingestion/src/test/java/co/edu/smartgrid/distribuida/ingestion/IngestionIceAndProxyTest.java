package co.edu.smartgrid.distribuida.ingestion;

import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.comun.estado.ReglasEstado;
import co.edu.smartgrid.comun.modelo.Datagrama;
import co.edu.smartgrid.comun.modelo.LoteDatagramas;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.comun.topologia.Topologia;
import co.edu.smartgrid.distribuida.ice.IceHelper;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.ObjectAdapter;
import com.zeroc.Ice.Util;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import smartgrid.telemetry.BatchResponse;
import smartgrid.telemetry.DatagramBatchDto;
import smartgrid.telemetry.DatagramDto;
import smartgrid.telemetry.FieldReportDto;
import smartgrid.telemetry.FieldReportResponse;
import smartgrid.telemetry.InvalidRequestException;
import smartgrid.telemetry.ServiceUnavailableException;
import smartgrid.telemetry.TelemetryIngestorPrx;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IngestionIceAndProxyTest {

    private static final Instant T0 = Instant.parse("2025-01-01T00:00:00Z");
    private static Topologia topologia;
    private static DatagramBatchValidator validator;

    @BeforeAll
    static void init() {
        String dataDir = System.getProperty("smartgrid.data-dir", "data");
        topologia = Topologia.cargar(Path.of(dataDir));
        validator = new DatagramBatchValidator(topologia, CatalogoEventosCampo.porDefecto());
    }

    @Test
    void enrutaCriticosYNormalesYDetectaDuplicadosYRechazosPorIce() throws Exception {
        List<PublishedBatch> published = new ArrayList<>();
        List<ReporteCampo> publishedReports = new ArrayList<>();
        EventProducer stubProducer = new EventProducer() {
            @Override
            public void publishBatches(List<BatchPublishItem> items) {
                for (BatchPublishItem item : items) {
                    published.add(new PublishedBatch(item.loteId(), item.transformadorId(), item.datagramas(), item.critical()));
                }
            }

            @Override
            public void publishFieldReport(Instant recibidoEn, ReporteCampo reporte) {
                publishedReports.add(reporte);
            }
        };

        IngestionProxy proxy = new IngestionProxy(validator, new IdempotentReceiver(), stubProducer,
                ReglasEstado.porDefecto());

        try (Communicator comm = IceHelper.initialize(Map.of("TestAdapter.Endpoints", "tcp -h 127.0.0.1 -p 0"))) {
            ObjectAdapter adapter = comm.createObjectAdapter("TestAdapter");
            var objPrx = adapter.add(new TelemetryIngestorI(proxy), Util.stringToIdentity("TelemetryIngestor"));
            adapter.activate();

            TelemetryIngestorPrx client = TelemetryIngestorPrx.checkedCast(objPrx);
            String idNormal = UUID.randomUUID().toString();
            String idCritico = UUID.randomUUID().toString();
            String idInvalido = UUID.randomUUID().toString();

            DatagramBatchDto batch = new DatagramBatchDto(
                    UUID.randomUUID().toString(),
                    T0.toString(),
                    new DatagramDto[] {
                        dto(idNormal, "SM-0001", "T-101", "NORMAL"),
                        dto(idCritico, "SM-0002", "T-101", "LAST_GASP"),
                        dto(idNormal, "SM-0001", "T-101", "NORMAL"), // duplicado en mismo lote
                        dto(idInvalido, "SM-9999", "T-101", "NORMAL") // inválido
                    }
            );

            BatchResponse resp = client.submitDatagramBatch(batch);
            assertThat(resp.results).hasSize(4);
            assertThat(resp.results[0].status).isEqualTo("ACCEPTED");
            assertThat(resp.results[1].status).isEqualTo("ACCEPTED");
            assertThat(resp.results[2].status).isEqualTo("DUPLICATE");
            assertThat(resp.results[3].status).isEqualTo("REJECTED");

            assertThat(published).hasSize(2);
            assertThat(published).anyMatch(p -> p.critical() && p.datagramas().size() == 1);
            assertThat(published).anyMatch(p -> !p.critical() && p.datagramas().size() == 1);

            FieldReportDto report = new FieldReportDto(
                    UUID.randomUUID().toString(), "CUAD-03", "T-101", "SM-0002",
                    "FUSIBLE_PRIMARIO_FUNDIDO", T0.toString(), T0.toString(), "", "");
            FieldReportResponse repResp = client.submitFieldReport(report);
            assertThat(repResp.result).isEqualTo("ACCEPTED");
            assertThat(client.submitFieldReport(report).result).isEqualTo("DUPLICATE");
            assertThat(publishedReports).hasSize(1);
        }
    }

    @Test
    void laRutaPrioritariaLaDefineLaConfiguracionYNoLaPrioridadDelTexto() throws Exception {
        List<PublishedBatch> published = new ArrayList<>();
        EventProducer stub = new EventProducer() {
            @Override
            public void publishBatches(List<BatchPublishItem> items) {
                for (BatchPublishItem item : items) {
                    published.add(new PublishedBatch(item.loteId(), item.transformadorId(), item.datagramas(), item.critical()));
                }
            }

            @Override
            public void publishFieldReport(Instant recibidoEn, ReporteCampo reporte) { }
        };
        IngestionProxy proxy = new IngestionProxy(validator, new IdempotentReceiver(), stub, ReglasEstado.porDefecto());

        DatagramBatchDto batch = new DatagramBatchDto(UUID.randomUUID().toString(), T0.toString(), new DatagramDto[] {
            dto(UUID.randomUUID().toString(), "SM-0001", "T-101", "NORMAL"),
            dto(UUID.randomUUID().toString(), "SM-0002", "T-101", "LAST_GASP"),
            dto(UUID.randomUUID().toString(), "SM-0003", "T-101", "TAMPER_ALARM"),
            dto(UUID.randomUUID().toString(), "SM-0004", "T-101", "VOLTAGE_SAG"),
            dto(UUID.randomUUID().toString(), "SM-0005", "T-101", "OVERLOAD"),
            dto(UUID.randomUUID().toString(), "SM-0006", "T-101", "CODIGO_NUEVO")
        });
        proxy.ingestBatch(batch, T0);

        PublishedBatch criticos = published.stream().filter(PublishedBatch::critical).findFirst().orElseThrow();
        PublishedBatch normales = published.stream().filter(p -> !p.critical()).findFirst().orElseThrow();
        assertThat(criticos.datagramas()).extracting(Datagrama::codigoEvento)
                .containsExactlyInAnyOrder("LAST_GASP", "TAMPER_ALARM");
        assertThat(normales.datagramas()).extracting(Datagrama::codigoEvento)
                .containsExactlyInAnyOrder("NORMAL", "VOLTAGE_SAG", "OVERLOAD", "CODIGO_NUEVO");
    }

    @Test
    void cuentaAceptadosDuplicadosRechazadosDesconocidosYErroresDelBroker() throws Exception {
        boolean[] caido = {false};
        EventProducer producer = new EventProducer() {
            @Override
            public void publishBatches(List<BatchPublishItem> items) {
                if (caido[0]) {
                    throw new KafkaEventProducer.BrokerUnavailableException("down", new RuntimeException());
                }
            }

            @Override
            public void publishFieldReport(Instant recibidoEn, ReporteCampo reporte) { }
        };
        IngestionProxy proxy = new IngestionProxy(validator, new IdempotentReceiver(), producer,
                ReglasEstado.porDefecto());
        String repetido = UUID.randomUUID().toString();

        proxy.ingestBatch(new DatagramBatchDto(UUID.randomUUID().toString(), T0.toString(), new DatagramDto[] {
            dto(repetido, "SM-0001", "T-101", "NORMAL"),
            dto(repetido, "SM-0001", "T-101", "NORMAL"),
            dto(UUID.randomUUID().toString(), "SM-0002", "T-101", "CODIGO_NUEVO"),
            dto(UUID.randomUUID().toString(), "SM-9999", "T-101", "NORMAL")
        }), T0);

        ContadoresIngestion c = proxy.contadores();
        assertThat(c.aceptados()).isEqualTo(2);
        assertThat(c.duplicados()).isEqualTo(1);
        assertThat(c.rechazados()).isEqualTo(1);
        assertThat(c.desconocidos()).isEqualTo(1);
        assertThat(c.erroresBroker()).isZero();

        caido[0] = true;
        assertThatThrownBy(() -> proxy.ingestBatch(new DatagramBatchDto(UUID.randomUUID().toString(), T0.toString(),
                new DatagramDto[] {dto(UUID.randomUUID().toString(), "SM-0003", "T-101", "NORMAL")}), T0))
                .isInstanceOf(ServiceUnavailableException.class);
        assertThat(c.erroresBroker()).isEqualTo(1);
        // lo que no se publicó no cuenta como aceptado
        assertThat(c.resumen()).contains("aceptados=2", "duplicados=1", "rechazados=1", "desconocidos=1",
                "errores_broker=1");
    }

    @Test
    void siKafkaFallaElReintentoDelEmisorSeProcesaYNoSeTrataComoDuplicado() throws Exception {
        boolean[] caido = {true};
        List<PublishedBatch> published = new ArrayList<>();
        EventProducer producer = new EventProducer() {
            @Override
            public void publishBatches(List<BatchPublishItem> items) {
                if (caido[0]) {
                    throw new KafkaEventProducer.BrokerUnavailableException("down", new RuntimeException());
                }
                for (BatchPublishItem item : items) {
                    published.add(new PublishedBatch(item.loteId(), item.transformadorId(), item.datagramas(), item.critical()));
                }
            }

            @Override
            public void publishFieldReport(Instant recibidoEn, ReporteCampo reporte) {
                if (caido[0]) {
                    throw new KafkaEventProducer.BrokerUnavailableException("down", new RuntimeException());
                }
            }
        };
        IngestionProxy proxy = new IngestionProxy(validator, new IdempotentReceiver(), producer,
                ReglasEstado.porDefecto());
        DatagramBatchDto batch = new DatagramBatchDto(UUID.randomUUID().toString(), T0.toString(), new DatagramDto[] {
            dto(UUID.randomUUID().toString(), "SM-0001", "T-101", "NORMAL"),
            dto(UUID.randomUUID().toString(), "SM-0002", "T-101", "LAST_GASP")
        });
        assertThatThrownBy(() -> proxy.ingestBatch(batch, T0)).isInstanceOf(ServiceUnavailableException.class);

        caido[0] = false;
        BatchResponse reintento = proxy.ingestBatch(batch, T0);
        assertThat(reintento.results).extracting(r -> r.status).containsExactly("ACCEPTED", "ACCEPTED");
        assertThat(published).flatExtracting(PublishedBatch::datagramas).hasSize(2);

        FieldReportDto report = new FieldReportDto(UUID.randomUUID().toString(), "CUAD-03", "T-101", "SM-0002",
                "FUSIBLE_PRIMARIO_FUNDIDO", T0.toString(), T0.toString(), "", "");
        caido[0] = true;
        assertThatThrownBy(() -> proxy.ingestFieldReport(report, T0)).isInstanceOf(ServiceUnavailableException.class);
        caido[0] = false;
        assertThat(proxy.ingestFieldReport(report, T0).result).isEqualTo("ACCEPTED");
    }

    @Test
    void rechazaLoteMayorDe1000YPropagaFalloDeKafka() {
        EventProducer failingProducer = new EventProducer() {
            @Override
            public void publishBatches(List<BatchPublishItem> items) {
                throw new KafkaEventProducer.BrokerUnavailableException("down", new RuntimeException());
            }

            @Override
            public void publishFieldReport(Instant recibidoEn, ReporteCampo reporte) {
                throw new KafkaEventProducer.BrokerUnavailableException("down", new RuntimeException());
            }
        };

        IngestionProxy proxy = new IngestionProxy(validator, new IdempotentReceiver(), failingProducer,
                ReglasEstado.porDefecto());

        DatagramDto[] tooMany = new DatagramDto[LoteDatagramas.TAMANO_MAXIMO + 1];
        for (int i = 0; i < tooMany.length; i++) {
            tooMany[i] = dto(UUID.randomUUID().toString(), "SM-0001", "T-101", "NORMAL");
        }
        assertThatThrownBy(() -> proxy.ingestBatch(new DatagramBatchDto(UUID.randomUUID().toString(), T0.toString(), tooMany), T0))
                .isInstanceOf(InvalidRequestException.class);

        DatagramBatchDto one = new DatagramBatchDto(UUID.randomUUID().toString(), T0.toString(),
                new DatagramDto[] { dto(UUID.randomUUID().toString(), "SM-0001", "T-101", "NORMAL") });
        assertThatThrownBy(() -> proxy.ingestBatch(one, T0))
                .isInstanceOf(ServiceUnavailableException.class);
    }

    private static DatagramDto dto(String id, String meter, String trafo, String code) {
        return new DatagramDto(id, meter, trafo, T0.toString(), 120.0, 0.5, 10.0, code, T0.toString());
    }

    private record PublishedBatch(UUID loteId, String trafo, List<Datagrama> datagramas, boolean critical) { }
}
