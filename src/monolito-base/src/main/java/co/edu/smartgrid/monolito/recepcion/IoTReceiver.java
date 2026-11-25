package co.edu.smartgrid.monolito.recepcion;

import co.edu.smartgrid.comun.modelo.RespuestaLote;
import co.edu.smartgrid.comun.modelo.RespuestaReporte;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/**
 * IoT-Receiver: los endpoints de recepción del contrato (docs/contrato-datagrama.md). Sin sesión: los emisores no son
 * usuarios humanos. {@code recibido_en} lo fija el backend aquí, al entrar la petición.
 */
@RestController
public class IoTReceiver {

    private final RecepcionService recepcion;

    public IoTReceiver(RecepcionService recepcion) {
        this.recepcion = recepcion;
    }

    @PostMapping(path = "/api/v1/datagramas/lote", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public RespuestaLote lote(@RequestBody JsonNode cuerpo) {
        return recepcion.recibirLote(cuerpo, Instant.now());
    }

    @PostMapping(path = "/api/v1/reportes-campo", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public RespuestaReporte reporte(@RequestBody JsonNode cuerpo) {
        return recepcion.recibirReporte(cuerpo);
    }
}
