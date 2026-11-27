package co.edu.smartgrid.distribuida.processing;

import co.edu.smartgrid.comun.estado.CatalogoEventosCampo;
import co.edu.smartgrid.comun.estado.ReglasEstado;
import co.edu.smartgrid.comun.topologia.Topologia;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.nio.file.Path;

@SpringBootApplication
public class ProcessingApp {

    public static void main(String[] args) {
        SpringApplication.run(ProcessingApp.class, args);
    }

    @Bean
    public ObjectMapper objectMapper() {
        ObjectMapper m = new ObjectMapper();
        m.registerModule(new JavaTimeModule());
        m.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        return m;
    }

    @Bean
    public Topologia topologia(@Value("${smartgrid.data-dir:data}") Path dataDir) {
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
