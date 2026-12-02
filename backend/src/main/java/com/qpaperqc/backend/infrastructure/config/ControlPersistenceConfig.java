package com.qpaperqc.backend.infrastructure.config;

import jakarta.persistence.EntityManagerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;
import java.util.Properties;

@Configuration
@EnableJpaRepositories(
        basePackages = "com.qpaperqc.backend.infrastructure.persistence.control.repository",
        entityManagerFactoryRef = "controlEntityManagerFactory",
        transactionManagerRef = "controlTransactionManager"
)
public class ControlPersistenceConfig {

    @Bean
    @DependsOn("controlFlyway")
    public LocalContainerEntityManagerFactoryBean controlEntityManagerFactory(
            @Qualifier(DataSourceConfig.CONTROL_DATA_SOURCE) DataSource controlDataSource) {
        LocalContainerEntityManagerFactoryBean emf = new LocalContainerEntityManagerFactoryBean();
        emf.setDataSource(controlDataSource);
        emf.setPackagesToScan("com.qpaperqc.backend.infrastructure.persistence.control.entity");
        emf.setPersistenceUnitName("control");
        emf.setJpaVendorAdapter(new HibernateJpaVendorAdapter());

        Properties jpaProperties = new Properties();
        jpaProperties.setProperty("hibernate.hbm2ddl.auto", "validate");
        emf.setJpaProperties(jpaProperties);

        return emf;
    }

    @Bean
    public PlatformTransactionManager controlTransactionManager(
            @Qualifier("controlEntityManagerFactory") EntityManagerFactory controlEntityManagerFactory) {
        return new JpaTransactionManager(controlEntityManagerFactory);
    }
}
