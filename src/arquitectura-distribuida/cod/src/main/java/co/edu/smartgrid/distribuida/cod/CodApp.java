package co.edu.smartgrid.distribuida.cod;

import co.edu.smartgrid.comun.topologia.Topologia;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.nio.file.Path;

@SpringBootApplication
@EnableScheduling
public class CodApp {

    public static void main(String[] args) {
        SpringApplication.run(CodApp.class, args);
    }

    @Bean
    public Topologia topologia(@Value("${smartgrid.data-dir:data}") Path dataDir) {
        return Topologia.cargar(dataDir);
    }
}
