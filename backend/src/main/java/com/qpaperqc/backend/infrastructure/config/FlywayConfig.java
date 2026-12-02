package com.qpaperqc.backend.infrastructure.config;

import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

@Configuration
public class FlywayConfig {

    @Bean
    public Flyway controlFlyway(@Qualifier(DataSourceConfig.CONTROL_DATA_SOURCE) DataSource controlDataSource) {
        Flyway flyway = Flyway.configure()
                .dataSource(controlDataSource)
                .locations("classpath:db/migration/control")
                .load();
        flyway.migrate();
        return flyway;
    }
}
