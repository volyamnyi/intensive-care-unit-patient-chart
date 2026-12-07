package com.superhumans.shifthandover.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.*;

import com.superhumans.entity.core.User;
import com.superhumans.entity.core.UserRole;
import com.superhumans.repository.core.UserRepository;
import com.superhumans.shifthandover.domain.AdministrativeConfirmationPolicy;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import liquibase.integration.spring.SpringLiquibase;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class HandoverAuthorityServiceTest {
    private SingleConnectionDataSource ds;
    private JdbcTemplate jdbc;
    private TransactionTemplate tx;
    private HandoverUserContext users;
    private HandoverAuthorityService service;
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-27T06:00:00Z"), ZoneOffset.UTC);
    private final HandoverService.Actor admin = new HandoverService.Actor(10, "ADMINISTRATOR");
    private final UUID department = UUID.randomUUID();
    private final java.util.List<com.superhumans.audit.AuditEvent> events = new java.util.ArrayList<>();

    @BeforeEach
    void setup() throws Exception {
        JdbcDataSource raw = new JdbcDataSource();
        raw.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL");
        ds = new SingleConnectionDataSource(raw.getConnection(), true);
        SpringLiquibase migration = new SpringLiquibase();
        migration.setDataSource(ds);
        migration.setChangeLog("classpath:/db/handover/db.changelog-master.yaml");
        migration.afterPropertiesSet();
        jdbc = new JdbcTemplate(ds);
        tx = new TransactionTemplate(new JdbcTransactionManager(ds));
        UserRepository repository = mock(UserRepository.class);
        when(repository.findById(anyLong())).thenAnswer(call -> {
            long id = call.getArgument(0);
            UserRole role = switch ((int) id) {
                case 1 -> UserRole.DOCTOR;
                case 2 -> UserRole.HEAD_OF_DEPARTMENT;
                case 10 -> UserRole.ADMINISTRATOR;
                default -> UserRole.GUEST;
            };
            return Optional.of(User.builder().id(id).role(role).deleted(false).build());
        });
        users = new HandoverUserContext(repository);
        service = service(jdbc, clock);
    }

    @AfterEach
    void close() {
        ds.destroy();
    }

    @Test
    void bootstrapMembershipDoesNotAutomaticallyGrantConfirmation() {
        service.changeMember(admin, department, 2, member(-1, true, true));
        service.changeMember(admin, department, 1, member(-1, true, true));
        assertTrue(service.membership(admin, department, 1).managesAssignments());
        assertEquals(2, count("handover_membership_audit"));
        var grants = new AdministrativeGrantService(jdbc, tx, clock);
        assertFalse(grants.permits(2, AdministrativeConfirmationPolicy.Role.HEAD_OF_DEPARTMENT, department, department));
        var granted = service.createGrant(admin, grant(2));
        assertTrue(grants.permits(2, AdministrativeConfirmationPolicy.Role.HEAD_OF_DEPARTMENT, department, department));
        assertEquals(0, service.grant(admin, granted.id()).version());
    }

    @Test
    void memberReplayVersionsAndIdempotencyPayloadConflict() {
        var command = member(-1, true, false);
        var created = service.changeMember(admin, department, 1, command);
        assertEquals(created, service.changeMember(admin, department, 1, command));
        assertEquals(1, count("handover_membership_audit"));
        failure(409, () -> service.changeMember(admin, department, 1, member(-1, true, false)));
        failure(409, () -> service.changeMember(admin, department, 1,
                new HandoverAuthorityService.MemberChange(command.requestKey(), -1, true, true, "Changed payload")));
        var revoked = service.changeMember(admin, department, 1, member(0, false, false));
        assertEquals(1, revoked.version());
        assertFalse(service.membership(admin, department, 1).active());
        failure(409, () -> service.changeMember(admin, department, 1, member(0, true, false)));
    }

    @Test
    void roleAndTargetChecksCannotBeBypassed() {
        for (String role : new String[] {"HEAD_OF_DEPARTMENT", "DOCTOR", "NURSE"}) {
            failure(403, () -> service.changeMember(new HandoverService.Actor(2, role), department, 1, member(-1, true, true)));
        }
        failure(422, () -> service.changeMember(admin, department, 99, member(-1, true, false)));
        failure(422, () -> service.createGrant(admin, grant(1)));
        failure(422, () -> service.createGrant(admin, grant(2)));
        failure(400, () -> service.changeMember(admin, department, 1, member(-1, false, true)));
        assertEquals(0, count("handover_administrative_grants"));
    }

    @Test
    void grantReplaySurvivesExpiryAndRevokeReplayIsStable() {
        var command = grant(10);
        var created = service.createGrant(admin, command);
        var later = service(jdbc, Clock.fixed(clock.instant().plusSeconds(7200), ZoneOffset.UTC));
        assertEquals(created, later.createGrant(admin, command));
        var revoke = new HandoverAuthorityService.Revoke(UUID.randomUUID(), 0, "Revoke synthetic authority");
        var result = service.revokeGrant(admin, created.id(), revoke);
        assertEquals(result, service.revokeGrant(admin, created.id(), revoke));
        assertNotNull(service.grant(admin, created.id()).revokedAt());
        failure(409, () -> service.revokeGrant(admin, created.id(),
                new HandoverAuthorityService.Revoke(UUID.randomUUID(), 0, "Stale revoke")));
        assertEquals(2, count("handover_authority_audit"));
        assertEquals(1, events.stream().filter(event -> "handover.authority.grant".equals(event.action())).count());
        assertEquals(1, events.stream().filter(event -> "handover.authority.revoke".equals(event.action())).count());
        assertEquals("HandoverAuthorityGrant", events.getFirst().target().entityType());
    }

    @ParameterizedTest
    @ValueSource(strings = {"INSERT INTO handover_membership_audit", "INSERT INTO handover_authority_commands"})
    void membershipAndReplayRollBackWhenMandatoryWriteFails(String prefix) {
        JdbcTemplate broken = spy(jdbc);
        doThrow(new IllegalStateException("Synthetic mandatory failure")).when(broken)
                .update(startsWith(prefix), any(Object[].class));
        assertThrows(IllegalStateException.class,
                () -> service(broken, clock).changeMember(admin, department, 1, member(-1, true, true)));
        assertEquals(0, count("handover_department_members"));
        assertEquals(0, count("handover_membership_audit"));
        assertEquals(0, count("handover_authority_commands"));
    }

    @Test
    void grantAndRevokeRollBackIfReplayJournalCannotCommit() {
        JdbcTemplate broken = spy(jdbc);
        doThrow(new IllegalStateException("Synthetic journal failure")).when(broken)
                .update(startsWith("INSERT INTO handover_authority_commands"), any(Object[].class));
        assertThrows(IllegalStateException.class, () -> service(broken, clock).createGrant(admin, grant(10)));
        assertEquals(0, count("handover_administrative_grants"));
        assertEquals(0, count("handover_authority_audit"));
        var created = service.createGrant(admin, grant(10));
        assertThrows(IllegalStateException.class, () -> service(broken, clock).revokeGrant(admin, created.id(),
                new HandoverAuthorityService.Revoke(UUID.randomUUID(), 0, "Must roll back")));
        assertNull(service.grant(admin, created.id()).revokedAt());
        assertEquals(1, count("handover_authority_audit"));
    }

    private HandoverAuthorityService service(JdbcTemplate template, Clock time) {
        return new HandoverAuthorityService(template, tx, time, users,
                new AdministrativeGrantService(template, tx, time), HandoverAuditFixture.recording(events));
    }

    private HandoverAuthorityService.MemberChange member(int version, boolean active, boolean manages) {
        return new HandoverAuthorityService.MemberChange(UUID.randomUUID(), version, active, manages, "Explicit synthetic authority");
    }

    private HandoverAuthorityService.GrantCreate grant(long userId) {
        return new HandoverAuthorityService.GrantCreate(UUID.randomUUID(), userId, department, clock.instant(),
                clock.instant().plusSeconds(3600), "Explicit synthetic grant");
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private void failure(int status, org.junit.jupiter.api.function.Executable action) {
        assertEquals(status, assertThrows(HandoverFailure.class, action).status());
    }
}
