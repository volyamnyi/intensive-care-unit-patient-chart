package com.superhumans.equipment;

import com.superhumans.audit.AuditActionDefinition.ActionType;
import com.superhumans.audit.AuditActionDefinition.DataClass;
import com.superhumans.audit.AuditActionDefinition.EventClass;
import com.superhumans.audit.AuditEvent;
import com.superhumans.entity.core.UserRole;
import com.superhumans.exception.BadRequestException;
import com.superhumans.exception.VersionConflictException;
import com.superhumans.service.PermissionService;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Personal equipment access administration. The controller is a thin HTTP
 * adapter; reads/writes and history/audit are service-owned. The command and
 * its canonical event share the core transaction through
 * {@link EquipmentCommandExecutor}.
 */
@Service
public class EquipmentAccessService {

    public enum Level { NONE, WORKER, MANAGER }

    public record Member(long id, String name, String login, Level level, int revision) {
    }

    public record ChangeResult(boolean changed, long userId, long actorId, Level oldLevel,
                               Level newLevel, int newRevision) {
    }

    private record UserState(long id, UserRole role, boolean deleted, Level level, int revision) {
    }

    private final JdbcTemplate coreJdbc;
    private final EquipmentCommandExecutor executor;

    public EquipmentAccessService(@Qualifier("coreJdbcTemplate") JdbcTemplate coreJdbc,
                                  EquipmentCommandExecutor executor) {
        this.coreJdbc = coreJdbc;
        this.executor = executor;
    }

    public List<Member> list() {
        return coreJdbc.query("""
                SELECT id, full_name, login, role, equipment_access, equipment_access_revision
                FROM users
                WHERE is_deleted IS NOT TRUE
                ORDER BY full_name, login
                """, (row, number) -> {
                    UserRole role;
                    try {
                        role = UserRole.valueOf(row.getString("role"));
                    } catch (IllegalArgumentException unknownRole) {
                        return null;
                    }
                    if (!PermissionService.isEquipmentEligible(role)) {
                        return null;
                    }
                    return new Member(
                            row.getLong("id"),
                            row.getString("full_name"),
                            row.getString("login"),
                            levelOf(row.getString("equipment_access")),
                            row.getInt("equipment_access_revision"));
                }).stream().filter(member -> member != null).toList();
    }

    public void change(long userId, Level level, Integer revision, Long actorId) {
        if (level == null || revision == null || revision < 0) {
            throw new BadRequestException("Некоректний рівень або ревізія доступу");
        }
        if (actorId == null || actorId <= 0) {
            throw new BadRequestException("Не визначено автора зміни доступу");
        }
        executor.execute(
                () -> apply(userId, level, revision, actorId),
                result -> result.changed() ? event(result) : null);
    }

    private ChangeResult apply(long userId, Level level, int revision, long actorId) {
        List<UserState> rows = coreJdbc.query("""
                SELECT id, role, is_deleted, equipment_access, equipment_access_revision
                FROM users WHERE id = ? FOR UPDATE
                """, (row, number) -> {
                    UserRole role;
                    try {
                        role = UserRole.valueOf(row.getString("role"));
                    } catch (IllegalArgumentException unknownRole) {
                        role = null;
                    }
                    return new UserState(
                            row.getLong("id"),
                            role,
                            Boolean.TRUE.equals(row.getObject("is_deleted", Boolean.class)),
                            levelOf(row.getString("equipment_access")),
                            row.getInt("equipment_access_revision"));
                }, userId);
        if (rows.isEmpty()) {
            throw new VersionConflictException("Працівника не знайдено або його не можна призначати");
        }
        UserState current = rows.get(0);
        if (current.deleted() || !PermissionService.isEquipmentEligible(current.role())) {
            throw new VersionConflictException("Працівника не можна призначати");
        }
        if (current.revision() != revision) {
            throw new VersionConflictException("Доступ уже змінено. Оновіть список");
        }
        if (current.level() == level) {
            return new ChangeResult(false, userId, actorId, current.level(), level, current.revision());
        }
        int updated = coreJdbc.update("""
                UPDATE users
                SET equipment_access = ?, equipment_access_revision = equipment_access_revision + 1
                WHERE id = ? AND equipment_access_revision = ? AND is_deleted IS NOT TRUE
                """, level.name(), userId, revision);
        if (updated != 1) {
            throw new VersionConflictException("Доступ уже змінено. Оновіть список");
        }
        int newRevision = revision + 1;
        coreJdbc.update("""
                INSERT INTO equipment_access_change(user_id, revision, access_level, changed_by)
                VALUES (?, ?, ?, ?)
                """, userId, newRevision, level.name(), actorId);
        return new ChangeResult(true, userId, actorId, current.level(), level, newRevision);
    }

    private AuditEvent event(ChangeResult result) {
        return AuditEvent.builder()
                .actor(new AuditEvent.AuditActor(
                        AuditEvent.ActorType.USER, Long.toString(result.actorId()), null, null,
                        Set.of(), null, null))
                .eventClass(EventClass.SECURITY)
                .module("platform")
                .functionalArea("equipment")
                .action(EquipmentAuditActions.ACCESS_CHANGE)
                .actionType(ActionType.ROLE_CHANGE)
                .target(new AuditEvent.AuditTarget("User", Long.toString(result.userId()), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .affectedRecords(1)
                .changes(List.of(new AuditEvent.AuditChange(
                        "equipmentAccess", AuditEvent.ChangeType.TRANSITION, DataClass.IDENTIFIER,
                        result.oldLevel().name(), result.newLevel().name())))
                .source(AuditEvent.AuditSource.API)
                .build();
    }

    private static Level levelOf(String value) {
        if (value == null) {
            return Level.NONE;
        }
        try {
            return Level.valueOf(value);
        } catch (IllegalArgumentException unknownLevel) {
            return Level.NONE;
        }
    }
}