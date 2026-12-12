package com.superhumans.equipment;

import com.superhumans.audit.AuditActionDefinition.ActionType;
import com.superhumans.audit.AuditActionDefinition.EventClass;
import com.superhumans.audit.AuditEvent;
import com.superhumans.exception.BadRequestException;
import tools.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

/**
 * Catalog and immutable check snapshots. The server owns the identity, time,
 * room and item names; the client only supplies the UUID, room, kind and
 * answers/notes. A repeated UUID is compared against the original snapshot,
 * never against the current inventory, so later moves/corrections cannot
 * change history.
 */
@Service
public class EquipmentCheckService {

    public record CatalogItem(int room, String location, int id, String name) {
    }

    public record Submission(UUID id, Integer room, String kind, Map<Integer, Boolean> answers,
                             Map<Integer, String> notes) {
    }

    public record CreateResult(boolean created, UUID checkId, long actorId, int room, String kind,
                               int itemCount) {
    }

    public record HistoryRow(UUID id, String location, String inspector, String kind, String time,
                             int revision, String items) {
    }

    private record Item(int id, String name) {
    }

    private final JdbcTemplate coreJdbc;
    private final EquipmentCommandExecutor executor;
    private final ObjectMapper json;

    public EquipmentCheckService(@Qualifier("coreJdbcTemplate") JdbcTemplate coreJdbc,
                                 EquipmentCommandExecutor executor, ObjectMapper json) {
        this.coreJdbc = coreJdbc;
        this.executor = executor;
        this.json = json;
    }

    public List<CatalogItem> catalog() {
        return coreJdbc.query("""
                SELECT r.id AS room, r.name AS location, e.id, e.name
                FROM equipment_room r
                JOIN equipment_item e ON e.room_id = r.id AND e.active
                ORDER BY r.id, e.id
                """, (row, number) -> new CatalogItem(
                row.getInt("room"), row.getString("location"),
                row.getInt("id"), row.getString("name")));
    }

    public List<HistoryRow> history(LocalDate from, LocalDate to) {
        if (from == null || to == null) {
            throw new BadRequestException("Потрібні обидві дати періоду");
        }
        if (to.isBefore(from)) {
            throw new BadRequestException("Кінець періоду не може бути раніше початку");
        }
        return coreJdbc.query("""
                SELECT id, room_name AS location, full_name AS inspector, kind,
                    to_char(created_at AT TIME ZONE 'Europe/Kyiv', 'DD.MM.YYYY HH24:MI') AS time,
                    revision, COALESCE(corrected_items, items)::text AS items
                FROM equipment_check
                WHERE created_at >= (?::date::timestamp AT TIME ZONE 'Europe/Kyiv')
                  AND created_at < ((?::date + 1)::timestamp AT TIME ZONE 'Europe/Kyiv')
                ORDER BY created_at DESC, id ASC
                """, (row, number) -> new HistoryRow(
                row.getObject("id", UUID.class),
                row.getString("location"),
                row.getString("inspector"),
                row.getString("kind"),
                row.getString("time"),
                row.getInt("revision"),
                row.getString("items")), from, to);
    }

    public void create(Submission submission, Long actorId) {
        if (submission == null || submission.id() == null
                || submission.room() == null || submission.room() <= 0
                || submission.kind() == null
                || !("weekly".equals(submission.kind()) || "extra".equals(submission.kind()))
                || submission.answers() == null || submission.answers().isEmpty()
                || submission.answers().size() > 500
                || actorId == null || actorId <= 0) {
            throw new BadRequestException("Некоректні дані перевірки");
        }
        Submission normalized = normalizeNotes(submission);
        executor.execute(
                () -> apply(normalized, actorId),
                result -> result.created() ? event(result) : null);
    }

    private CreateResult apply(Submission submission, long actorId) {
        if (existing(submission, actorId)) {
            return new CreateResult(false, submission.id(), actorId, submission.room(),
                    submission.kind(), submission.answers().size());
        }

        List<String> roomName = coreJdbc.query(
                "SELECT name FROM equipment_room WHERE id = ? FOR SHARE",
                (row, number) -> row.getString(1), submission.room());
        if (roomName.isEmpty()) {
            throw new BadRequestException("Приміщення не знайдено");
        }
        List<Item> items = coreJdbc.query("""
                SELECT id, name FROM equipment_item
                WHERE room_id = ? AND active ORDER BY id FOR SHARE
                """, (row, number) -> new Item(row.getInt(1), row.getString(2)), submission.room());
        if (items.isEmpty()) {
            throw new BadRequestException("У приміщенні немає активного обладнання");
        }
        validateAnswers(submission, items);

        List<String> fullName = coreJdbc.query(
                "SELECT full_name FROM users WHERE id = ? AND is_deleted IS NOT TRUE",
                (row, number) -> row.getString(1), actorId);
        if (fullName.isEmpty()) {
            throw new BadRequestException("Виконавця не знайдено");
        }

        String itemsJson = snapshotJson(submission, items);
        int inserted = coreJdbc.update("""
                INSERT INTO equipment_check(id, user_id, full_name, room_id, room_name, kind, items)
                VALUES (?, ?, ?, ?, ?, ?, ?::jsonb)
                ON CONFLICT (id) DO NOTHING
                """, submission.id(), actorId, fullName.get(0), submission.room(),
                roomName.get(0), submission.kind(), itemsJson);
        if (inserted == 0) {
            if (existing(submission, actorId)) {
                return new CreateResult(false, submission.id(), actorId, submission.room(),
                        submission.kind(), submission.answers().size());
            }
            throw new BadRequestException("Перевірку з таким ID уже збережено з іншим вмістом");
        }
        return new CreateResult(true, submission.id(), actorId, submission.room(),
                submission.kind(), submission.answers().size());
    }

    private boolean existing(Submission submission, long actorId) {
        List<Map<String, Object>> rows = coreJdbc.queryForList("""
                SELECT user_id, room_id, kind, items FROM equipment_check WHERE id = ?
                """, submission.id());
        if (rows.isEmpty()) {
            return false;
        }
        Map<String, Object> row = rows.get(0);
        long originalActor = ((Number) row.get("user_id")).longValue();
        int originalRoom = ((Number) row.get("room_id")).intValue();
        String originalKind = String.valueOf(row.get("kind"));
        if (originalActor != actorId || originalRoom != submission.room()
                || !originalKind.equals(submission.kind())) {
            throw new BadRequestException("Перевірку з таким ID уже збережено з іншим вмістом");
        }
        Map<Integer, Boolean> originalAnswers = new LinkedHashMap<>();
        Map<Integer, String> originalNotes = new LinkedHashMap<>();
        try {
            JsonNode items = json.readTree(String.valueOf(row.get("items")));
            for (JsonNode item : items) {
                int id = item.get("id").asInt();
                originalAnswers.put(id, item.get("ok").asBoolean());
                JsonNode note = item.get("note");
                if (note != null && !note.isNull()) {
                    originalNotes.put(id, note.asText());
                }
            }
        } catch (RuntimeException failure) {
            throw new BadRequestException("Збережена перевірка має некоректний склад");
        }
        if (!originalAnswers.equals(submission.answers()) || !originalNotes.equals(submission.notes())) {
            throw new BadRequestException("Перевірку з таким ID уже збережено з іншим вмістом");
        }
        return true;
    }

    private void validateAnswers(Submission submission, List<Item> items) {
        Set<Integer> active = items.stream().map(Item::id).collect(Collectors.toSet());
        for (Map.Entry<Integer, Boolean> answer : submission.answers().entrySet()) {
            if (answer.getKey() == null || answer.getValue() == null || !active.contains(answer.getKey())) {
                throw new BadRequestException("Відповідь містить невідому або неактивну позицію");
            }
        }
        if ("weekly".equals(submission.kind())) {
            if (!submission.answers().keySet().equals(active)) {
                throw new BadRequestException("Планова перевірка має містити всі активні позиції");
            }
        } else if (submission.answers().isEmpty()) {
            throw new BadRequestException("Позапланова перевірка не може бути порожньою");
        }
        for (Map.Entry<Integer, String> note : submission.notes().entrySet()) {
            if (!submission.answers().containsKey(note.getKey())
                    || !Boolean.FALSE.equals(submission.answers().get(note.getKey()))
                    || note.getValue() == null || note.getValue().isBlank()
                    || note.getValue().length() > 1000) {
                throw new BadRequestException("Опис несправності некоректний");
            }
        }
    }

    private Submission normalizeNotes(Submission submission) {
        submission.answers().forEach((id, value) -> {
            if (id == null || value == null) {
                throw new BadRequestException("Відповідь містить некоректне значення");
            }
        });
        Map<Integer, String> notes = new LinkedHashMap<>();
        if (submission.notes() != null) {
            submission.notes().forEach((id, note) -> {
                if (id == null || note == null || note.isBlank() || note.length() > 1000) {
                    throw new BadRequestException("Опис несправності некоректний");
                }
                notes.put(id, note.strip());
            });
        }
        return new Submission(submission.id(), submission.room(), submission.kind(),
                Map.copyOf(submission.answers()), Map.copyOf(notes));
    }

    private String snapshotJson(Submission submission, List<Item> items) {
        List<Map<String, Object>> snapshot = new ArrayList<>();
        for (Item item : items) {
            if (!submission.answers().containsKey(item.id())) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", item.id());
            row.put("name", item.name());
            row.put("ok", submission.answers().get(item.id()));
            row.put("note", submission.notes().get(item.id()));
            snapshot.add(row);
        }
        try {
            return json.writeValueAsString(snapshot);
        } catch (RuntimeException failure) {
            throw new BadRequestException("Не вдалося сформувати склад перевірки");
        }
    }

    private AuditEvent event(CreateResult result) {
        return AuditEvent.builder()
                .actor(new AuditEvent.AuditActor(
                        AuditEvent.ActorType.USER, Long.toString(result.actorId()), null, null,
                        Set.of(), null, null))
                .eventClass(EventClass.BUSINESS)
                .module("platform")
                .functionalArea("equipment")
                .action(EquipmentAuditActions.CHECK_CREATE)
                .actionType(ActionType.CREATE)
                .target(new AuditEvent.AuditTarget(
                        "EquipmentCheck", result.checkId().toString(), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .affectedRecords(1)
                .source(AuditEvent.AuditSource.API)
                .build();
    }
}