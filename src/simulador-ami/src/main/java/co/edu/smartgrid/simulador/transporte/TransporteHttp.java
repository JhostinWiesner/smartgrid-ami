package co.edu.smartgrid.simulador.transporte;

import co.edu.smartgrid.comun.modelo.LoteDatagramas;
import co.edu.smartgrid.comun.modelo.ReporteCampo;
import co.edu.smartgrid.comun.modelo.RespuestaLote;
import co.edu.smartgrid.comun.modelo.RespuestaReporte;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** HTTP/JSON según el contrato: POST /api/v1/datagramas/lote y POST /api/v1/reportes-campo. */
public final class TransporteHttp implements Transporte {

    static final String RUTA_LOTE = "/api/v1/datagramas/lote";
    static final String RUTA_REPORTE = "/api/v1/reportes-campo";

    private final HttpClient cliente;
    private final String base;
    private final Duration timeout;

    public TransporteHttp(String urlBase) {
        this(urlBase, Duration.ofSeconds(5), Duration.ofSeconds(10));
    }

    public TransporteHttp(String urlBase, Duration conexion, Duration timeout) {
        this.base = urlBase.endsWith("/") ? urlBase.substring(0, urlBase.length() - 1) : urlBase;
        this.timeout = timeout;
        this.cliente = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(conexion).build();
    }

    @Override
    public RespuestaLote enviarLote(LoteDatagramas lote) throws IOException {
        return post(RUTA_LOTE, lote, RespuestaLote.class);
    }

    @Override
    public RespuestaReporte enviarReporte(ReporteCampo reporte) throws IOException {
        return post(RUTA_REPORTE, reporte, RespuestaReporte.class);
    }

    private <T> T post(String ruta, Object cuerpo, Class<T> tipo) throws IOException {
        HttpRequest peticion = HttpRequest.newBuilder(URI.create(base + ruta))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(Json.mapper().writeValueAsBytes(cuerpo)))
                .build();
        HttpResponse<byte[]> respuesta;
        try {
            respuesta = cliente.send(peticion, HttpResponse.BodyHandlers.ofByteArray());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Envío interrumpido", e);
        }
        int estado = respuesta.statusCode();
        if (estado == 200) {
            return Json.mapper().readValue(respuesta.body(), tipo);
        }
        boolean permanente = estado >= 400 && estado < 500 && estado != 408 && estado != 429;
        throw new TransporteException("HTTP " + estado + " en " + ruta, permanente);
    }
}
