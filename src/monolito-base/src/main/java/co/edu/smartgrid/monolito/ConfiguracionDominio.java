package co.edu.smartgrid.monolito;

import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.comun.estado.ReglasEstado;
import co.edu.smartgrid.comun.topologia.Topologia;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;

/** Expone como beans los objetos de dominio de {@code comun} (topología y reglas, cargados una sola vez). */
@Configuration
public class ConfiguracionDominio {

    @Bean
    public Topologia topologia(@Value("${smartgrid.data-dir}") Path dataDir) {
        return Topologia.cargar(dataDir);
    }

    @Bean
    public ReglasEstado reglasEstado() {
        return ReglasEstado.porDefecto();
    }

    @Bean
    public CatalogoEventosCampo catalogoEventosCampo() {
        return CatalogoEventosCampo.porDefecto();
    }
}
