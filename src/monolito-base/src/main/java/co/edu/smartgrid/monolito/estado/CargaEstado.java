package co.edu.smartgrid.monolito.estado;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Al arrancar reconstruye la caché del estado vigente desde {@code operacion.estado_actual}. */
@Component
@Order(3)
public class CargaEstado implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(CargaEstado.class);

    private final CurrentStatusCache cache;

    public CargaEstado(CurrentStatusCache cache) {
        this.cache = cache;
    }

    @Override
    public void run(ApplicationArguments args) {
        cache.cargar();
        LOG.info("Estado vigente cargado en memoria");
    }
}
