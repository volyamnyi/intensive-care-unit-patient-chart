package com.superhumans.equipment;

import com.superhumans.audit.AuditActionDefinition.ActionType;
import com.superhumans.audit.AuditActionDefinition.EventClass;
import com.superhumans.audit.AuditEvent;
import com.superhumans.exception.BadRequestException;
import com.superhumans.exception.VersionConflictException;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Two independent recipient lists stored on the schedule row. Addresses are
 * normalized before the command (trim, split on semicolons/newlines, Jakarta
 * Mail validation, case-insensitive dedup preserving the first spelling) and
 * joined with "; ". Only {@code recipients_revision} advances; the schedule
 * day/time/revision are untouched. The update and its audit fact share one core
 * transaction; audit carries no addresses.
 */
@Service
public class EquipmentRecipientsService {

    public record Recipients(String faults, String missed, Integer revision) {
    }

    private record Stored(String faults, String missed, int revision) {
    }

    /** Field-specific validation failure for a 400 with a stable code. */
    public static class InvalidFieldException extends RuntimeException {
        private final String field;

        public InvalidFieldException(String field) {
            super("Invalid recipient list: " + field);
            this.field = field;
        }

        public String field() {
            return field;
        }
    }

    private static final Pattern COMMA = Pattern.compile(",");

    private final JdbcTemplate coreJdbc;
    private final EquipmentCommandExecutor executor;

    public EquipmentRecipientsService(@Qualifier("coreJdbcTemplate") JdbcTemplate coreJdbc,
                                      EquipmentCommandExecutor executor) {
        this.coreJdbc = coreJdbc;
        this.executor = executor;
    }

    public Recipients read() {
        List<Stored> rows = coreJdbc.query("""
                SELECT fault_recipients, missed_recipients, recipients_revision
                FROM equipment_check_schedule WHERE singleton
                """, (row, number) -> new Stored(
                row.getString("fault_recipients"),
                row.getString("missed_recipients"),
                row.getInt("recipients_revision")));
        if (rows.isEmpty()) {
            throw new IllegalStateException("Графік перевірок не налаштований");
        }
        Stored stored = rows.get(0);
        return new Recipients(stored.faults(), stored.missed(), stored.revision());
    }

    public Recipients update(Recipients input, Long actorId) {
        if (input == null || actorId == null || actorId <= 0
                || input.revision() == null || input.revision() < 0) {
            throw new BadRequestException("Некоректні дані отримувачів");
        }
        if (input.faults() == null) {
            throw new InvalidFieldException("faults");
        }
        if (input.missed() == null) {
            throw new InvalidFieldException("missed");
        }
        String faults = normalize(input.faults(), "faults");
        String missed = normalize(input.missed(), "missed");
        return executor.execute(
                () -> apply(faults, missed, input.revision()),
                result -> event(result, actorId));
    }

    private Recipients apply(String faults, String missed, int revision) {
        List<Integer> revisions = coreJdbc.query("""
                UPDATE equipment_check_schedule
                SET fault_recipients = ?, missed_recipients = ?,
                    recipients_revision = recipients_revision + 1
                WHERE singleton AND recipients_revision = ?
                RETURNING recipients_revision
                """, (row, number) -> row.getInt(1), faults, missed, revision);
        if (revisions.isEmpty()) {
            throw new VersionConflictException("Списки отримувачів уже змінено");
        }
        return new Recipients(faults, missed, revisions.get(0));
    }

    private static String normalize(String input, String field) {
        Map<String, String> unique = new LinkedHashMap<>();
        for (String token : input.split("[;\\r\\n]+")) {
            String email = token.strip();
            if (email.isEmpty()) {
                continue;
            }
            if (email.chars().anyMatch(Character::isWhitespace)
                    || COMMA.matcher(email).find()) {
                throw new InvalidFieldException(field);
            }
            try {
                InternetAddress address = new InternetAddress(email, true);
                address.validate();
                if (address.isGroup() || !email.equals(address.getAddress())) {
                    throw new InvalidFieldException(field);
                }
            } catch (AddressException failure) {
                throw new InvalidFieldException(field);
            }
            unique.putIfAbsent(email.toLowerCase(Locale.ROOT), email);
        }
        return String.join("; ", unique.values());
    }

    private AuditEvent event(Recipients result, long actorId) {
        return AuditEvent.builder()
                .actor(new AuditEvent.AuditActor(
                        AuditEvent.ActorType.USER, Long.toString(actorId), null, null,
                        Set.of(), null, null))
                .eventClass(EventClass.BUSINESS)
                .module("platform")
                .functionalArea("equipment")
                .action(EquipmentAuditActions.RECIPIENTS_CHANGE)
                .actionType(ActionType.UPDATE)
                .target(new AuditEvent.AuditTarget("EquipmentSchedule", "singleton", null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .affectedRecords(1)
                .source(AuditEvent.AuditSource.API)
                .build();
    }
}