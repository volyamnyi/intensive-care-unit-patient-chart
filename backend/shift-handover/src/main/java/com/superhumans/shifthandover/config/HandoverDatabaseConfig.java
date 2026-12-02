package com.superhumans.shifthandover.config;

import javax.sql.DataSource;
import java.time.Clock;
import com.superhumans.shifthandover.service.AdministrativeGrantService;
import com.superhumans.shifthandover.service.HandoverSourceGuard;
import com.superhumans.shifthandover.service.HandoverService;
import com.superhumans.shifthandover.service.ManualHandoverSourceGuard;
import com.superhumans.shifthandover.service.HandoverClinicalService;
import com.superhumans.shifthandover.service.HandoverAmendmentService;
import com.superhumans.shifthandover.service.HandoverRecipientService;
import com.superhumans.shifthandover.service.HandoverQueryService;
import com.superhumans.shifthandover.service.HandoverReportService;
import com.superhumans.shifthandover.service.HandoverSourceChangeService;
import com.superhumans.shifthandover.service.HandoverMaterialityService;
import com.superhumans.shifthandover.service.HandoverListPprService;
import com.superhumans.shifthandover.service.HandoverCalendarService;
import com.superhumans.shifthandover.service.HandoverDutyService;
import com.superhumans.shifthandover.service.HandoverPatientPprService;
import com.superhumans.shifthandover.service.HandoverPprViewService;
import com.superhumans.shifthandover.service.HandoverSourceEventService;
import com.superhumans.shifthandover.service.HandoverTaskService;
import com.superhumans.shifthandover.service.HandoverNextShiftService;
import com.superhumans.shifthandover.service.HandoverStatisticsService;
import com.superhumans.service.PermissionService;
import com.superhumans.shifthandover.service.HandoverDepartmentService;
import com.superhumans.shifthandover.service.HandoverDirectoryService;
import com.superhumans.shifthandover.service.HandoverNotificationService;
import com.superhumans.shifthandover.service.HandoverNotificationTransport;
import com.superhumans.shifthandover.service.UnconfiguredHandoverNotificationTransport;
import com.superhumans.handovercontract.HandoverPrescriptionDirectory;
import com.superhumans.repository.core.UserRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import com.superhumans.shifthandover.service.HandoverAuthorityService;
import com.superhumans.shifthandover.service.HandoverUserContext;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import liquibase.integration.spring.SpringLiquibase;

/** Isolated opt-in pool; never participates in the legacy chained manager. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "app.handover.enabled", havingValue = "true")
public class HandoverDatabaseConfig {
    @Bean
    @ConfigurationProperties("app.handover.datasource")
    public HikariConfig handoverPoolProperties() {
        HikariConfig config = new HikariConfig();
        config.setMaximumPoolSize(2);
        config.setMinimumIdle(0);
        config.setConnectionTimeout(5000);
        config.setPoolName("handover");
        return config;
    }

    @Bean(destroyMethod = "close")
    public HikariDataSource handoverDataSource(
            @Qualifier("handoverPoolProperties") HikariConfig config) {
        if (config.getJdbcUrl() == null || !config.getJdbcUrl().startsWith("jdbc:postgresql:")
                || config.getUsername() == null || config.getUsername().isBlank()
                || config.getPassword() == null || config.getPassword().isBlank()) {
            throw new IllegalStateException("Explicit handover PostgreSQL settings required: "
                    + "app.handover.datasource.jdbc-url, username and a non-blank password");
        }
        return new HikariDataSource(config);
    }

    @Bean
    public SpringLiquibase handoverLiquibase(
            @Qualifier("handoverDataSource") DataSource dataSource) {
        SpringLiquibase liquibase = new SpringLiquibase();
        liquibase.setDataSource(dataSource);
        liquibase.setChangeLog("classpath:/db/handover/db.changelog-master.yaml");
        return liquibase;
    }

    @Bean
    public JdbcTransactionManager handoverTransactionManager(
            @Qualifier("handoverDataSource") DataSource dataSource) {
        return new JdbcTransactionManager(dataSource);
    }

    @Bean
    public JdbcTemplate handoverJdbcTemplate(
            @Qualifier("handoverDataSource") DataSource dataSource) {
        return new JdbcTemplate(dataSource);
    }

    @Bean
    public AdministrativeGrantService handoverAdministrativeGrantService(
            @Qualifier("handoverJdbcTemplate") JdbcTemplate jdbc,
            @Qualifier("handoverTransactionManager") JdbcTransactionManager manager) {
        return new AdministrativeGrantService(jdbc, new TransactionTemplate(manager), Clock.systemUTC());
    }

    @Bean
    @ConditionalOnMissingBean(HandoverSourceGuard.class)
    public ManualHandoverSourceGuard handoverManualSources(
            @Qualifier("handoverJdbcTemplate") JdbcTemplate jdbc,
            ObjectProvider<HandoverPrescriptionDirectory> prescriptions) {
        return new ManualHandoverSourceGuard(jdbc, prescriptions::getIfAvailable);
    }

    @Bean
    public HandoverService handoverService(
            @Qualifier("handoverJdbcTemplate") JdbcTemplate jdbc,
            @Qualifier("handoverTransactionManager") JdbcTransactionManager manager,
            HandoverSourceGuard sources,
            ObjectProvider<HandoverPrescriptionDirectory> prescriptions) {
        return new HandoverService(jdbc, new TransactionTemplate(manager), Clock.systemUTC(), sources,
                prescriptions::getIfAvailable);
    }

    @Bean
    public HandoverAuthorityService handoverAuthorityService(
            @Qualifier("handoverJdbcTemplate") JdbcTemplate jdbc,
            @Qualifier("handoverTransactionManager") JdbcTransactionManager manager,
            HandoverUserContext users, AdministrativeGrantService grants, PermissionService permissions) {
        return new HandoverAuthorityService(jdbc, new TransactionTemplate(manager), Clock.systemUTC(), users, grants, permissions);
    }

    @Bean
    public HandoverClinicalService handoverClinicalService(HandoverService core,
            @Qualifier("handoverJdbcTemplate") JdbcTemplate jdbc,
            ObjectProvider<HandoverPrescriptionDirectory> prescriptions) {
        return new HandoverClinicalService(core, jdbc, Clock.systemUTC(), prescriptions::getIfAvailable);
    }

    @Bean
    public HandoverAmendmentService handoverAmendmentService(HandoverService core,
            @Qualifier("handoverJdbcTemplate") JdbcTemplate jdbc,
            @Qualifier("handoverTransactionManager") JdbcTransactionManager manager, HandoverUserContext users) {
        return new HandoverAmendmentService(core, jdbc, new TransactionTemplate(manager), Clock.systemUTC(), users);
    }

    @Bean
    public HandoverRecipientService handoverRecipientService(HandoverService core,
            @Qualifier("handoverJdbcTemplate") JdbcTemplate jdbc,
            @Qualifier("handoverTransactionManager") JdbcTransactionManager manager, HandoverUserContext users) {
        return new HandoverRecipientService(core, jdbc, new TransactionTemplate(manager), users);
    }

    @Bean
    public HandoverQueryService handoverQueryService(HandoverService core,
            @Qualifier("handoverJdbcTemplate") JdbcTemplate jdbc,
            @Qualifier("handoverTransactionManager") JdbcTransactionManager manager,
            ObjectProvider<HandoverPrescriptionDirectory> prescriptions,
            UserRepository users) {
        return new HandoverQueryService(core, jdbc, new TransactionTemplate(manager), Clock.systemUTC(),
                prescriptions::getIfAvailable, users);
    }

    @Bean
    public HandoverPatientPprService handoverPatientPprService(HandoverService core, HandoverDutyService duty,
            com.superhumans.mis.MisService mis,
            @Qualifier("handoverJdbcTemplate") JdbcTemplate jdbc,
            @Qualifier("handoverTransactionManager") JdbcTransactionManager manager) {
        return new HandoverPatientPprService(core, jdbc, new TransactionTemplate(manager), duty, mis,
                Clock.systemUTC());
    }

    @Bean
    public HandoverPprViewService handoverPprViewService(HandoverService core,
            HandoverPatientPprService ppr,
            @Qualifier("handoverJdbcTemplate") JdbcTemplate jdbc,
            @Qualifier("handoverTransactionManager") JdbcTransactionManager manager,
            ObjectProvider<HandoverPrescriptionDirectory> prescriptions) {
        return new HandoverPprViewService(core, ppr, jdbc, new TransactionTemplate(manager),
                prescriptions::getIfAvailable);
    }

    @Bean
    public HandoverDutyService handoverDutyService(HandoverService core,
            @Qualifier("handoverJdbcTemplate") JdbcTemplate jdbc,
            @Qualifier("handoverTransactionManager") JdbcTransactionManager manager) {
        return new HandoverDutyService(core, jdbc, new TransactionTemplate(manager), Clock.systemUTC());
    }

    @Bean
    public HandoverCalendarService handoverCalendarService(HandoverService core,
            HandoverQueryService queries,
            @Qualifier("handoverJdbcTemplate") JdbcTemplate jdbc,
            @Qualifier("handoverTransactionManager") JdbcTransactionManager manager,
            UserRepository users,
            @Value("${app.handover.calendar.horizon-days:14}") int horizonDays,
            @Value("${app.handover.calendar.catch-up-days:7}") int catchUpDays) {
        return new HandoverCalendarService(core, queries, jdbc, new TransactionTemplate(manager),
                Clock.systemUTC(), users, horizonDays, catchUpDays);
    }

    @Bean
    public HandoverReportService handoverReportService(HandoverService core,
            @Qualifier("handoverJdbcTemplate") JdbcTemplate jdbc,
            @Qualifier("handoverTransactionManager") JdbcTransactionManager manager,
            ObjectProvider<HandoverPrescriptionDirectory> prescriptions) {
        return new HandoverReportService(core, jdbc, new TransactionTemplate(manager), Clock.systemUTC(),
                prescriptions::getIfAvailable);
    }

    @Bean
    public HandoverSourceChangeService handoverSourceChangeService(HandoverService core,
            @Qualifier("handoverJdbcTemplate") JdbcTemplate jdbc,
            @Qualifier("handoverTransactionManager") JdbcTransactionManager manager) {
        return new HandoverSourceChangeService(core, jdbc, new TransactionTemplate(manager), Clock.systemUTC());
    }

    @Bean
    public HandoverDirectoryService handoverDirectoryService(HandoverService core,
            @Qualifier("handoverJdbcTemplate") JdbcTemplate jdbc,
            UserRepository users,
            ObjectProvider<HandoverPrescriptionDirectory> prescriptions) {
        return new HandoverDirectoryService(core, jdbc, users, prescriptions::getIfAvailable);
    }

    @Bean
    public HandoverDepartmentService handoverDepartmentService(
            @Qualifier("handoverJdbcTemplate") JdbcTemplate jdbc,
            ObjectProvider<HandoverPrescriptionDirectory> prescriptions,
            PermissionService permissions,
            UserRepository users) {
        return new HandoverDepartmentService(jdbc, prescriptions::getIfAvailable, Clock.systemUTC(), permissions, users);
    }

    @Bean
    public HandoverStatisticsService handoverStatisticsService(HandoverService core,
            @Qualifier("handoverJdbcTemplate") JdbcTemplate jdbc,
            @Qualifier("handoverTransactionManager") JdbcTransactionManager manager) {
        return new HandoverStatisticsService(core, jdbc, new TransactionTemplate(manager), Clock.systemUTC());
    }

    @Bean
    public HandoverMaterialityService handoverMaterialityService(HandoverService core,
            @Qualifier("handoverJdbcTemplate") JdbcTemplate jdbc,
            @Qualifier("handoverTransactionManager") JdbcTransactionManager manager) {
        return new HandoverMaterialityService(core, jdbc, new TransactionTemplate(manager), Clock.systemUTC());
    }

    @Bean
    public HandoverSourceEventService handoverSourceEventService(HandoverService core,
            HandoverSourceChangeService changes, HandoverMaterialityService materiality,
            @Qualifier("handoverJdbcTemplate") JdbcTemplate jdbc,
            @Qualifier("handoverTransactionManager") JdbcTransactionManager manager,
            ObjectProvider<HandoverPrescriptionDirectory> prescriptions) {
        return new HandoverSourceEventService(core, changes, jdbc, new TransactionTemplate(manager),
                Clock.systemUTC(), materiality, prescriptions::getIfAvailable);
    }

    @Bean
    public HandoverListPprService handoverListPprService(HandoverService core,
            @Qualifier("handoverJdbcTemplate") JdbcTemplate jdbc,
            @Qualifier("handoverTransactionManager") JdbcTransactionManager manager,
            ObjectProvider<HandoverPrescriptionDirectory> prescriptions) {
        return new HandoverListPprService(core, jdbc, new TransactionTemplate(manager), Clock.systemUTC(),
                prescriptions::getIfAvailable);
    }

    @Bean
    public HandoverTaskService handoverTaskService(HandoverService core,
            @Qualifier("handoverJdbcTemplate") JdbcTemplate jdbc,
            @Qualifier("handoverTransactionManager") JdbcTransactionManager manager,
            ObjectProvider<HandoverPrescriptionDirectory> prescriptions) {
        return new HandoverTaskService(core, jdbc, new TransactionTemplate(manager), Clock.systemUTC(),
                prescriptions::getIfAvailable);
    }

    @Bean
    public HandoverNextShiftService handoverNextShiftService(HandoverService core,
            @Qualifier("handoverJdbcTemplate") JdbcTemplate jdbc,
            @Qualifier("handoverTransactionManager") JdbcTransactionManager manager) {
        return new HandoverNextShiftService(core, jdbc, new TransactionTemplate(manager), Clock.systemUTC());
    }

    @Bean
    @ConditionalOnMissingBean(HandoverNotificationTransport.class)
    public UnconfiguredHandoverNotificationTransport handoverNotificationTransport() {
        return new UnconfiguredHandoverNotificationTransport();
    }

    @Bean
    public HandoverNotificationService handoverNotificationService(HandoverService core,
            @Qualifier("handoverJdbcTemplate") JdbcTemplate jdbc,
            @Qualifier("handoverTransactionManager") JdbcTransactionManager manager,
            HandoverNotificationTransport transport) {
        return new HandoverNotificationService(core, jdbc, new TransactionTemplate(manager), Clock.systemUTC(), transport);
    }
}
