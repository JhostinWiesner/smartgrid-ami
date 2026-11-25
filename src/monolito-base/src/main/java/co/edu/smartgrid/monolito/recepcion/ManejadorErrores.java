package co.edu.smartgrid.monolito.recepcion;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/**
 * Códigos de error del contrato: 400 para una petición inválida (el emisor no reintenta) y 503 si la base no está
 * disponible (el emisor reintenta con backoff).
 */
@RestControllerAdvice(basePackageClasses = IoTReceiver.class)
public class ManejadorErrores {

    private static final Logger LOG = LoggerFactory.getLogger(ManejadorErrores.class);

    @ExceptionHandler({SolicitudInvalida.class, HttpMessageNotReadableException.class})
    public ResponseEntity<Map<String, String>> invalida(Exception e) {
        String mensaje = e instanceof SolicitudInvalida ? e.getMessage() : "JSON inválido";
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", mensaje));
    }

    @ExceptionHandler({DataAccessResourceFailureException.class, TransientDataAccessException.class})
    public ResponseEntity<Map<String, String>> baseNoDisponible(Exception e) {
        LOG.warn("Base de datos no disponible: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("error", "servicio no disponible"));
    }
}
