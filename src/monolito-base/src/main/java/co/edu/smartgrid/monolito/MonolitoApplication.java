package co.edu.smartgrid.monolito;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Línea base experimental (ADR 0009): un único proceso, llamadas síncronas en memoria y una sola base de datos.
 * Toda la lógica de dominio está en {@code comun}; este módulo orquesta E/S, HTTP y persistencia.
 * Paquetes y componentes del diagrama de despliegue base: ver docs/monolito.md y el ADR 0016.
 */
@SpringBootApplication
public class MonolitoApplication {

    public static void main(String[] args) {
        // ADR 0005: todo el tiempo en UTC, sea cual sea la zona de la máquina
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"));
        SpringApplication.run(MonolitoApplication.class, args);
    }
}
