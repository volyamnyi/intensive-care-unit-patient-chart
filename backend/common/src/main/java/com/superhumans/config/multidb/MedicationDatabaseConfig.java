package com.superhumans.config.multidb;

import javax.sql.DataSource;

import jakarta.persistence.EntityManagerFactory;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.transaction.PlatformTransactionManager;

import lombok.extern.slf4j.Slf4j;

@Slf4j
@Configuration
@EnableJpaRepositories(
        basePackages = "com.superhumans.medicationsheet.repository",
        entityManagerFactoryRef = "medEntityManagerFactory",
        transactionManagerRef = "medTransactionManager")
public class MedicationDatabaseConfig {

    @Bean("medDataSource")
    @Profile("!" + MedicationSqlServerLab.PROFILE)
    public DataSource medDataSource() {
        return MedicationSqlServerConnection.open(System::getenv);
    }

    @Bean("medDataSource")
    @Profile(MedicationSqlServerLab.PROFILE)
    public DataSource labDataSource(Environment environment) {
        String api = environment.getProperty("app.mis.api.base-url", "");
        if (!api.isBlank() && !"http://127.0.0.1:9099".equals(api)) {
            throw new IllegalStateException("LLPLab requires the local MIS stub");
        }
        return MedicationSqlServerLab.open(System::getenv);
    }

    /**
     * Transaction/JPA view of the med pool: lazily acquires a connection
     * (#423 item 2) so a request that touches one module DB no longer reserves
     * a connection in all four pools. The lab stand keeps its raw pool.
     */
    @Bean
    public DataSource medLazyDataSource(@Qualifier("medDataSource") DataSource dataSource) {
        return MultiDatabaseSupport.lazyTransactionDataSource(dataSource);
    }

    @Bean
    public LocalContainerEntityManagerFactoryBean medEntityManagerFactory(
            @Qualifier("medLazyDataSource") DataSource dataSource, Environment environment) {
        var factory = MultiDatabaseSupport.entityManagerFactory(dataSource,
                "com.superhumans.medicationsheet.entity", "com.superhumans.entity.base");
        var properties = factory.getJpaPropertyMap();
        properties.put("hibernate.dialect", "org.hibernate.dialect.SQLServerDialect");
        properties.put("hibernate.default_schema", "llp");
        properties.put("hibernate.use_nationalized_character_data", "true");
        log.info("LLP medication datasource: SQL Server (profiles: {})",
                environment.getActiveProfiles().length == 0
                        ? "default" : String.join(",", environment.getActiveProfiles()));
        return factory;
    }

    @Bean
    public PlatformTransactionManager medTransactionManager(
            @Qualifier("medEntityManagerFactory") EntityManagerFactory entityManagerFactory) {
        return MultiDatabaseSupport.transactionManager(entityManagerFactory);
    }
}
