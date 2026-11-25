package co.edu.smartgrid.monolito;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;

import org.springframework.beans.factory.annotation.Autowired;

/**
 * Base de las pruebas con PostgreSQL 16 real (Testcontainers, configuración por defecto: el postgresql.conf de 4 GB
 * es solo para las máquinas de los experimentos). Un único contenedor para toda la ejecución de pruebas.
 */
@SpringBootTest
public abstract class PruebaConBd {

    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16.6");

    static {
        POSTGRES.start();   // se detiene al terminar la JVM (Ryuk)
    }

    @Autowired
    protected JdbcTemplate jdbc;
    @Autowired
    private co.edu.smartgrid.monolito.persistencia.CargaCatalogo cargaCatalogo;
    @Autowired
    private co.edu.smartgrid.monolito.usuarios.CargaUsuarios cargaUsuarios;

    /** Vuelve a la carga inicial (operadores, asignaciones y usuarios) tras una prueba que los modifique. */
    protected void restaurarCargaInicial() {
        jdbc.update("DELETE FROM catalogo.asignacion");
        jdbc.update("DELETE FROM catalogo.operador");
        jdbc.update("DELETE FROM organizacion.usuario");
        var args = new org.springframework.boot.DefaultApplicationArguments();
        cargaCatalogo.run(args);
        cargaUsuarios.run(args);
    }

    @Autowired
    private co.edu.smartgrid.monolito.estado.CurrentStatusCache cacheEstado;

    /** Vacía los datos de tiempo real (lecturas, eventos y estado) y la caché del estado vigente. */
    protected void limpiarOperacion() {
        jdbc.execute("TRUNCATE operacion.lectura, operacion.evento, operacion.estado_actual, operacion.cambio_estado "
                + "RESTART IDENTITY");
        cacheEstado.reiniciar();
    }

    protected void limpiarHistorica() {
        jdbc.execute("TRUNCATE analitica.lectura_historica");
    }

    protected long contar(String tabla) {
        return jdbc.queryForObject("SELECT count(*) FROM " + tabla, Long.class);
    }
}
