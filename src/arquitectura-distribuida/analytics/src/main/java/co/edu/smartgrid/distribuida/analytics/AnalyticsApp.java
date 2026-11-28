package co.edu.smartgrid.distribuida.analytics;

import co.edu.smartgrid.comun.topologia.Topologia;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.nio.file.Path;

/** Nodo Analytics: ReportsCoordinator, ReportsService y ETL-Ingestor (perfil {@code precarga}). Ver ADR 0019. */
@SpringBootApplication
public class AnalyticsApp {

    public static void main(String[] args) {
        SpringApplication.run(AnalyticsApp.class, args);
    }

    @Bean
    public Topologia topologia(@Value("${smartgrid.data-dir:data}") String dataDir) {
        return Topologia.cargar(Path.of(dataDir));
    }
}
