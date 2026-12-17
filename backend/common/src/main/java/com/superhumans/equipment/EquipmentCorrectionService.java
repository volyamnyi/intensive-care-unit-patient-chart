package com.superhumans.equipment;

import com.superhumans.audit.AuditActionDefinition.ActionType;
import com.superhumans.audit.AuditActionDefinition.EventClass;
import com.superhumans.audit.AuditEvent;
import com.superhumans.exception.BadRequestException;
import com.superhumans.exception.NotFoundException;
import com.superhumans.exception.VersionConflictException;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Corrections change the effective representation of one item in an existing
 * checklist. The original {@code items}, room, time, author and kind stay
 * untouched; {@code corrected_items} is an append-only overlay advanced by one
 * revision per accepted correction.
 *
 * <p>Every accepted correction is one core transaction: row lock, idempotency
 * check by request UUID, optimistic revision check, single-item replacement and
 * the canonical {@code platform.equipment.check.correct} audit event. A replay
 * returns success without a row or an event; a different payload with the same
 * UUID, a stale revision or a concurrent winner returns 409.
 */
@Service
public class EquipmentCorrectionService {

    public record CorrectionRequest(UUID requestId, Integer revision, Integer item, Boolean ok,
                                    String note, String reason) {
    }

    public record CorrectionRow(int revision, String name, int item, boolean wasOk, String wasNote,
                                boolean ok, String note, String reason, String actor, String time) {
    }

    public record CorrectionResult(boolean created, UUID checkId, long actorId, int revision,
                                   int item) {
    }

    private record Target(int position, String previousItem) {
    }

    private final JdbcTemplate coreJdbc;
    private final EquipmentCommandExecutor executor;
    private final ObjectMapper json;

    public EquipmentCorrectionService(@Qualifier("coreJdbcTemplate") JdbcTemplate coreJdbc,
                                      EquipmentCommandExecutor executor, ObjectMapper json) {
        this.coreJdbc = coreJdbc;
        this.executor = executor;
        this.json = json;
    }

    public List<CorrectionRow> history(UUID checkId) {
        if (checkId == null || !exists(checkId)) {
            throw new NotFoundException("Перевірку не знайдено");
        }
        return coreJdbc.query("""
                SELECT revision,
                    previous_item->>'name' AS name,
                    item_id AS item,
                    (previous_item->>'ok')::boolean AS was_ok,
                    previous_item->>'note' AS was_note,
                    (corrected_item->>'ok')::boolean AS ok,
                    corrected_item->>'note' AS note,
                    reason,
                    actor_name AS actor,
                    to_char(changed_at AT TIME ZONE 'Europe/Kyiv',
                        'DD.MM.YYYY HH24:MI') AS time
                FROM equipment_check_correction
                WHERE check_id = ?
                ORDER BY revision DESC
                """, (row, number) -> new CorrectionRow(
                row.getInt("revision"),
                row.getString("name"),
                row.getInt("item"),
                row.getBoolean("was_ok"),
                row.getString("was_note"),
                row.getBoolean("ok"),
                row.getString("note"),
                row.getString("reason"),
                row.getString("actor"),
                row.getString("time")), checkId);
    }

    public void correct(UUID checkId, CorrectionRequest request, Long actorId) {
        if (checkId == null || request == null || actorId == null || actorId <= 0
                || request.requestId() == null
                || request.revision() == null || request.revision() < 0
                || request.item() == null || request.item() < 0
                || request.ok() == null) {
            throw new BadRequestException("Некоректні дані виправлення");
        }
        String reason = normalizeReason(request.reason());
        String note = normalizeNote(request.note());
        if (request.ok() && !note.isEmpty()) {
            throw new BadRequestException("Для справної позиції опис не потрібен");
        }
        executor.execute(
                () -> apply(checkId, request, actorId, reason, note),
                result -> result.created() ? event(result) : null);
    }

    private CorrectionResult apply(UUID checkId, CorrectionRequest request, long actorId,
                                   String reason, String note) {
        List<Integer> revisions = coreJdbc.query(
                "SELECT revision FROM equipment_check WHERE id = ? FOR UPDATE",
                (row, number) -> row.getInt(1), checkId);
        if (revisions.isEmpty()) {
            throw new NotFoundException("Перевірку не знайдено");
        }
        int revision = revisions.get(0);

        List<CorrectionRowReplay> replays = coreJdbc.query("""
                SELECT revision - 1 AS base, actor_id, reason, item_id,
                    (corrected_item->>'ok')::boolean AS ok,
                    COALESCE(corrected_item->>'note', '') AS note
                FROM equipment_check_correction
                WHERE check_id = ? AND request_id = ?
                """, (row, number) -> new CorrectionRowReplay(
                row.getInt("base"),
                ((Number) row.getObject("actor_id")).longValue(),
                row.getString("reason"),
                row.getInt("item_id"),
                row.getBoolean("ok"),
                row.getString("note")), checkId, request.requestId());
        if (!replays.isEmpty()) {
            CorrectionRowReplay prior = replays.get(0);
            boolean same = prior.baseRevision() == request.revision()
                    && prior.actorId() == actorId
                    && prior.item() == request.item()
                    && prior.ok() == request.ok()
                    && reason.equals(prior.reason())
                    && note.equals(prior.note());
            if (!same) {
                throw new VersionConflictException(
                        "Запит з таким ID уже оброблено з іншими даними");
            }
            // Identical replay after any later independent correction is a no-op.
            return new CorrectionResult(false, checkId, actorId, revision, request.item());
        }
        if (request.revision() != revision) {
            throw new VersionConflictException("Перевірку вже змінено");
        }

        List<Target> targets = coreJdbc.query("""
                SELECT (ordinality - 1) AS position, value AS previous_item
                FROM equipment_check c,
                    jsonb_array_elements(COALESCE(c.corrected_items, c.items)) WITH ORDINALITY
                WHERE c.id = ? AND (value->>'id')::integer = ?
                """, (row, number) -> new Target(
                ((Number) row.getObject("position")).intValue(),
                row.getString("previous_item")), checkId, request.item());
        if (targets.isEmpty()) {
            throw new BadRequestException("Позицію не знайдено в актуальному листі");
        }
        Target target = targets.get(0);
        JsonNode oldNode = readItem(target.previousItem());
        boolean oldOk = oldNode.get("ok").asBoolean();
        String oldNote = oldNode.hasNonNull("note") ? oldNode.get("note").asText() : null;
        String normalizedNewNote = note.isEmpty() ? null : note;
        if (oldOk == request.ok() && Objects.equals(oldNote, normalizedNewNote)) {
            throw new BadRequestException("Позиція вже має ці значення");
        }

        String correctedItem = correctedItem(oldNode, request.ok(), normalizedNewNote);
        List<String> actorNames = coreJdbc.query("""
                SELECT full_name FROM users
                WHERE id = ? AND is_deleted IS NOT TRUE
                """, (row, number) -> row.getString(1), actorId);
        if (actorNames.isEmpty()) {
            throw new BadRequestException("Виконавця не знайдено");
        }

        int inserted = coreJdbc.update("""
                INSERT INTO equipment_check_correction (check_id, revision, request_id, item_id,
                    previous_item, corrected_item, reason, actor_id, actor_name)
                VALUES (?, ?, ?, ?, ?::jsonb, ?::jsonb, ?, ?, ?)
                """, checkId, revision + 1, request.requestId(), request.item(),
                target.previousItem(), correctedItem, reason, actorId, actorNames.get(0));
        int updated = coreJdbc.update("""
                UPDATE equipment_check
                SET corrected_items = jsonb_set(
                        COALESCE(corrected_items, items), ARRAY[?]::text[], ?::jsonb),
                    revision = revision + 1
                WHERE id = ?
                """, Integer.toString(target.position()), correctedItem, checkId);
        if (inserted != 1 || updated != 1) {
            throw new IllegalStateException("Не вдалося зберегти виправлення");
        }
        return new CorrectionResult(true, checkId, actorId, revision + 1, request.item());
    }

    private boolean exists(UUID checkId) {
        return !coreJdbc.queryForList("SELECT 1 FROM equipment_check WHERE id = ?",
                Integer.class, checkId).isEmpty();
    }

    private JsonNode readItem(String value) {
        try {
            JsonNode item = json.readTree(value);
            if (!(item instanceof ObjectNode)) {
                throw new BadRequestException("Історичний склад перевірки некоректний");
            }
            return item;
        } catch (RuntimeException failure) {
            if (failure instanceof BadRequestException bad) {
                throw bad;
            }
            throw new BadRequestException("Історичний склад перевірки некоректний");
        }
    }

    private String correctedItem(JsonNode oldItem, boolean ok, String note) {
        ObjectNode corrected = ((ObjectNode) oldItem).deepCopy();
        corrected.put("ok", ok);
        if (note == null) {
            corrected.putNull("note");
        } else {
            corrected.put("note", note);
        }
        try {
            return json.writeValueAsString(corrected);
        } catch (RuntimeException failure) {
            throw new BadRequestException("Не вдалося сформувати виправлену позицію");
        }
    }

    private static String normalizeReason(String value) {
        String reason = value == null ? "" : value.strip();
        if (reason.isEmpty() || reason.length() > 1000) {
            throw new BadRequestException("Причина виправлення має містити 1–1000 символів");
        }
        return reason;
    }

    private static String normalizeNote(String value) {
        String note = value == null ? "" : value.strip();
        if (note.length() > 1000) {
            throw new BadRequestException("Опис несправності має містити до 1000 символів");
        }
        return note;
    }

    private AuditEvent event(CorrectionResult result) {
        return AuditEvent.builder()
                .actor(new AuditEvent.AuditActor(
                        AuditEvent.ActorType.USER, Long.toString(result.actorId()), null, null,
                        Set.of(), null, null))
                .eventClass(EventClass.BUSINESS)
                .module("platform")
                .functionalArea("equipment")
                .action(EquipmentAuditActions.CHECK_CORRECT)
                .actionType(ActionType.UPDATE)
                .target(new AuditEvent.AuditTarget(
                        "EquipmentCheck", result.checkId().toString(), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .affectedRecords(1)
                .source(AuditEvent.AuditSource.API)
                .build();
    }

    private record CorrectionRowReplay(int baseRevision, long actorId, String reason, int item,
                                       boolean ok, String note) {
    }
}