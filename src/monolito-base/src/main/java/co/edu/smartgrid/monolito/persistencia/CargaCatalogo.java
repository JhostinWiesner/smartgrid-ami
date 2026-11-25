package co.edu.smartgrid.monolito.persistencia;

import co.edu.smartgrid.comun.topologia.Topologia;
import co.edu.smartgrid.comun.usuarios.CargadorUsuarios;
import co.edu.smartgrid.comun.usuarios.Rol;
import co.edu.smartgrid.comun.usuarios.UsuarioConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.Map;

/**
 * Al arrancar carga con upsert el catálogo: red desde {@code data/} (vía {@code Topologia} de comun) y operadores
 * desde {@code config/operadores.csv}. Va antes que la carga de usuarios.
 */
@Component
@Order(1)
public class CargaCatalogo implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(CargaCatalogo.class);

    private final Topologia topologia;
    private final CatalogoRepository catalogo;

    public CargaCatalogo(Topologia topologia, CatalogoRepository catalogo) {
        this.topologia = topologia;
        this.catalogo = catalogo;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        catalogo.guardarRed(topologia);
        Map<String, String> usuarioDeOperador = new HashMap<>();
        for (UsuarioConfig u : CargadorUsuarios.usuarios()) {
            if (u.rol() == Rol.OPERADOR && u.operadorId() != null) {
                usuarioDeOperador.put(u.operadorId(), u.usuarioId());
            }
        }
        catalogo.guardarOperadores(CargadorUsuarios.operadores(), usuarioDeOperador::get);
        LOG.info("Catálogo cargado: {} circuitos, {} transformadores, {} dispositivos",
                topologia.circuitos().size(), topologia.transformadores().size(), topologia.dispositivos().size());
    }
}
