package com.superhumans.equipment;

import com.superhumans.audit.AuditActionDefinition.ActionType;
import com.superhumans.audit.AuditActionDefinition.DataClass;
import com.superhumans.audit.AuditActionDefinition.EventClass;
import com.superhumans.audit.AuditEvent;
import com.superhumans.audit.AuditEvent.ChangeType;
import com.superhumans.exception.BadRequestException;
import com.superhumans.exception.VersionConflictException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Room inventory and append-only movement history. Adding, moving and
 * returning are one core transaction each: a request-UUID advisory lock
 * serializes retries, the item row is locked before a move/return, the item
 * room and the history row change together, and the canonical Audit v2 event is
 * written by {@link EquipmentCommandExecutor} in the same transaction.
 *
 * <p>Adding has no source room and is therefore not a movement; the history
 * query joins both rooms and naturally excludes it. A return is only allowed
 * against the latest movement of the item and with the rooms reversed; the
 * unique {@code reversal_of} prevents reusing the same movement.
 */
@Service
public class EquipmentInventoryService {

    public record InventoryRow(int room, String location, Integer id, String name) {
    }

    public record MovementView(UUID id, int item, String name, String source, String destination,
                               int sourceId, int destinationId, boolean canReturn, String actor,
                               String reason, String time) {
    }

    public record ChangeRequest(UUID requestId, Integer item, Integer fromRoom, Integer toRoom,
                                String name, String reason, UUID reversalOf) {
    }

    public record ChangeResult(boolean created, UUID requestId, int itemId, Integer fromRoom,
                               int toRoom, long actorId) {
    }

    public record RetirementRequest(UUID requestId, Integer item, Integer room, String reason,
                                    String replacementName) {
    }

    public record RetirementView(UUID id, int item, String name, String source,
                                 Integer replacementId, String replacementName, String actor,
                                 String reason, String time) {
    }

    public record RetirementResult(boolean created, UUID requestId, int itemId,
                                   Integer replacementId, long actorId) {
    }

    private record ItemState(int roomId, String name, boolean active) {
    }

    private final JdbcTemplate coreJdbc;
    private final EquipmentCommandExecutor executor;

    public EquipmentInventoryService(@Qualifier("coreJdbcTemplate") JdbcTemplate coreJdbc,
                                     EquipmentCommandExecutor executor) {
        this.coreJdbc = coreJdbc;
        this.executor = executor;
    }

    public List<InventoryRow> inventory() {
        return coreJdbc.query("""
                SELECT r.id AS room, r.name AS location, e.id, e.name
                FROM equipment_room r
                LEFT JOIN equipment_item e ON e.room_id = r.id AND e.active
                ORDER BY r.id, e.id
                """, (row, number) -> new InventoryRow(
                row.getInt("room"),
                row.getString("location"),
                row.getObject("id", Integer.class),
                row.getString("name")));
    }

    public List<MovementView> movements() {
        return coreJdbc.query("""
                SELECT c.request_id AS id, c.item_id AS item, c.name,
                    source.name AS source, destination.name AS destination,
                    c.from_room AS source_id, c.to_room AS destination_id,
                    (e.active AND e.room_id = c.to_room AND row_number() OVER (
                        PARTITION BY c.item_id
                        ORDER BY c.changed_at DESC, c.request_id DESC) = 1) AS can_return,
                    u.full_name AS actor, c.reason,
                    to_char(c.changed_at AT TIME ZONE 'Europe/Kyiv',
                        'DD.MM.YYYY HH24:MI') AS time
                FROM equipment_inventory_change c
                JOIN equipment_item e ON e.id = c.item_id
                JOIN equipment_room source ON source.id = c.from_room
                JOIN equipment_room destination ON destination.id = c.to_room
                JOIN users u ON u.id = c.actor_id
                ORDER BY c.changed_at DESC, c.request_id DESC
                """, (row, number) -> new MovementView(
                row.getObject("id", UUID.class),
                row.getInt("item"),
                row.getString("name"),
                row.getString("source"),
                row.getString("destination"),
                row.getInt("source_id"),
                row.getInt("destination_id"),
                row.getBoolean("can_return"),
                row.getString("actor"),
                row.getString("reason"),
                row.getString("time")));
    }

    public List<RetirementView> retirements() {
        return coreJdbc.query("""
                SELECT t.request_id AS id, e.id AS item, e.name, r.name AS source,
                    n.id AS replacement_id, n.name AS replacement_name, u.full_name AS actor,
                    t.reason,
                    to_char(t.changed_at AT TIME ZONE 'Europe/Kyiv',
                        'DD.MM.YYYY HH24:MI') AS time
                FROM equipment_retirement t
                JOIN equipment_item e ON e.id = t.item_id
                JOIN equipment_room r ON r.id = t.room_id
                JOIN users u ON u.id = t.actor_id
                LEFT JOIN equipment_item n ON n.id = t.replacement_id
                ORDER BY t.changed_at DESC, t.request_id DESC
                """, (row, number) -> new RetirementView(
                row.getObject("id", UUID.class),
                row.getInt("item"),
                row.getString("name"),
                row.getString("source"),
                row.getObject("replacement_id", Integer.class),
                row.getString("replacement_name"),
                row.getString("actor"),
                row.getString("reason"),
                row.getString("time")));
    }

    public void retire(RetirementRequest request, Long actorId) {
        RetirementRequest normalized = validateRetirement(request, actorId);
        executor.execute(
                () -> applyRetirement(normalized, actorId),
                result -> result.created() ? retireEvent(result) : null);
    }

    public void change(ChangeRequest request, Long actorId) {
        Validated validated = validate(request, actorId);
        executor.execute(
                () -> apply(validated, actorId),
                result -> result.created() ? event(result) : null);
    }

    private Validated validate(ChangeRequest request, Long actorId) {
        if (request == null || actorId == null || actorId <= 0 || request.requestId() == null
                || request.toRoom() == null || request.toRoom() <= 0) {
            throw new BadRequestException("Некоректні дані зміни обладнання");
        }
        String reason = request.reason() == null ? "" : request.reason().strip();
        if (reason.isEmpty() || reason.length() > 1000) {
            throw new BadRequestException("Причина має містити 1–1000 символів");
        }
        String name = request.name() == null ? "" : request.name().strip();
        if (request.item() == null) {
            // Add: no item, source or reversal; a fresh name is required.
            if (request.fromRoom() != null || request.reversalOf() != null) {
                throw new BadRequestException("Додавання не має джерела чи посилання");
            }
            if (name.isEmpty() || name.length() > 250) {
                throw new BadRequestException("Назва має містити 1–250 символів");
            }
            return new Validated(request, reason, name, request.toRoom(), null, null);
        }
        if (request.fromRoom() == null || request.fromRoom() <= 0
                || request.fromRoom().equals(request.toRoom())) {
            throw new BadRequestException("Потрібні різні кабінети джерела та призначення");
        }
        if (!name.isEmpty()) {
            throw new BadRequestException("Назву переміщеного обладнання бере сервер");
        }
        return new Validated(request, reason, "", request.toRoom(), request.fromRoom(),
                request.reversalOf());
    }

    private ChangeResult apply(Validated validated, long actorId) {
        ChangeRequest request = validated.request();
        // Serialize retries with the same UUID (full-UUID hash, not just the low bits).
        coreJdbc.queryForList("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))",
                request.requestId().toString());

        List<Map<String, Object>> previous = coreJdbc.queryForList(
                "SELECT * FROM equipment_inventory_change WHERE request_id = ?",
                request.requestId());
        if (!previous.isEmpty()) {
            Map<String, Object> row = previous.get(0);
            if (!sameCommand(validated, row, actorId)) {
                throw new VersionConflictException(
                        "Запит з таким ID уже оброблено з іншими даними");
            }
            return new ChangeResult(false, request.requestId(),
                    ((Number) row.get("item_id")).intValue(),
                    row.get("from_room") == null ? null
                            : ((Number) row.get("from_room")).intValue(),
                    ((Number) row.get("to_room")).intValue(), actorId);
        }

        if (!roomExists(validated.toRoom())) {
            throw new BadRequestException("Кабінет призначення не знайдено");
        }
        int itemId;
        String itemName;
        Integer fromRoom = validated.fromRoom();
        if (request.item() == null) {
            Integer inserted = coreJdbc.queryForObject(
                    "INSERT INTO equipment_item(room_id, name) VALUES (?, ?) RETURNING id",
                    Integer.class, validated.toRoom(), validated.name());
            if (inserted == null) {
                throw new IllegalStateException("Не вдалося створити обладнання");
            }
            itemId = inserted;
            itemName = validated.name();
        } else {
            itemId = request.item();
            List<ItemState> states = coreJdbc.query("""
                    SELECT room_id, name, active FROM equipment_item WHERE id = ? FOR UPDATE
                    """, (row, number) -> new ItemState(
                    row.getInt("room_id"), row.getString("name"), row.getBoolean("active")),
                    itemId);
            if (states.isEmpty() || !states.get(0).active()) {
                throw new VersionConflictException("Обладнання недоступне");
            }
            ItemState state = states.get(0);
            itemName = state.name();
            if (request.reversalOf() != null) {
                List<Map<String, Object>> latest = coreJdbc.queryForList("""
                        SELECT request_id, from_room, to_room
                        FROM equipment_inventory_change
                        WHERE item_id = ?
                        ORDER BY changed_at DESC, request_id DESC
                        LIMIT 1
                        """, itemId);
                if (latest.isEmpty() || !request.reversalOf().equals(latest.get(0).get("request_id"))
                        || ((Number) latest.get(0).get("from_room")).intValue() != validated.toRoom()
                        || ((Number) latest.get(0).get("to_room")).intValue() != validated.fromRoom()) {
                    throw new VersionConflictException(
                            "Повернення не відповідає останньому переміщенню");
                }
            } else if (state.roomId() != validated.fromRoom()) {
                throw new VersionConflictException("Обладнання вже переміщено");
            }
            int updated = coreJdbc.update("""
                    UPDATE equipment_item SET room_id = ?
                    WHERE id = ? AND room_id = ? AND active
                    """, validated.toRoom(), itemId, validated.fromRoom());
            if (updated != 1) {
                throw new VersionConflictException("Обладнання вже переміщено");
            }
        }

        int inserted = coreJdbc.update("""
                INSERT INTO equipment_inventory_change (request_id, item_id, name, from_room,
                    to_room, actor_id, reason, reversal_of, changed_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, clock_timestamp())
                """, request.requestId(), itemId, itemName, fromRoom, validated.toRoom(),
                actorId, validated.reason(), request.reversalOf());
        if (inserted != 1) {
            throw new IllegalStateException("Не вдалося зберегти зміну обладнання");
        }
        return new ChangeResult(true, request.requestId(), itemId, fromRoom,
                validated.toRoom(), actorId);
    }

    private RetirementRequest validateRetirement(RetirementRequest request, Long actorId) {
        if (request == null || actorId == null || actorId <= 0 || request.requestId() == null
                || request.item() == null || request.item() <= 0
                || request.room() == null || request.room() <= 0) {
            throw new BadRequestException("Некоректні дані виведення обладнання");
        }
        String reason = request.reason() == null ? "" : request.reason().strip();
        if (reason.isEmpty() || reason.length() > 1000) {
            throw new BadRequestException("Причина має містити 1–1000 символів");
        }
        String replacement = request.replacementName() == null
                ? null : request.replacementName().strip();
        if (replacement != null && (replacement.isEmpty() || replacement.length() > 250)) {
            throw new BadRequestException("Назва заміни має містити 1–250 символів");
        }
        return new RetirementRequest(request.requestId(), request.item(), request.room(),
                reason, replacement);
    }

    private RetirementResult applyRetirement(RetirementRequest request, long actorId) {
        coreJdbc.queryForList("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))",
                request.requestId().toString());
        List<Map<String, Object>> previous = coreJdbc.queryForList("""
                SELECT t.item_id, t.room_id, t.actor_id, t.reason, t.replacement_id,
                    n.name AS replacement_name
                FROM equipment_retirement t
                LEFT JOIN equipment_item n ON n.id = t.replacement_id
                WHERE t.request_id = ?
                """, request.requestId());
        if (!previous.isEmpty()) {
            Map<String, Object> row = previous.get(0);
            boolean same = Objects.equals(actorId, ((Number) row.get("actor_id")).longValue())
                    && request.item().equals(((Number) row.get("item_id")).intValue())
                    && request.room().equals(((Number) row.get("room_id")).intValue())
                    && request.reason().equals(row.get("reason"))
                    && Objects.equals(request.replacementName(), row.get("replacement_name"));
            if (!same) {
                throw new VersionConflictException(
                        "Запит з таким ID уже оброблено з іншими даними");
            }
            Integer replacementId = row.get("replacement_id") == null ? null
                    : ((Number) row.get("replacement_id")).intValue();
            return new RetirementResult(false, request.requestId(), request.item(),
                    replacementId, actorId);
        }

        List<ItemState> states = coreJdbc.query("""
                SELECT room_id, name, active FROM equipment_item WHERE id = ? FOR UPDATE
                """, (row, number) -> new ItemState(
                row.getInt("room_id"), row.getString("name"), row.getBoolean("active")),
                request.item());
        if (states.isEmpty() || !states.get(0).active()
                || states.get(0).roomId() != request.room()) {
            throw new VersionConflictException("Обладнання вже переміщено або виведено");
        }
        if (retirementExists(request.item())) {
            throw new VersionConflictException("Обладнання вже виведено");
        }

        int deactivated = coreJdbc.update("""
                UPDATE equipment_item SET active = FALSE
                WHERE id = ? AND room_id = ? AND active
                """, request.item(), request.room());
        if (deactivated != 1) {
            throw new VersionConflictException("Обладнання вже переміщено або виведено");
        }
        Integer replacementId = null;
        if (request.replacementName() != null) {
            replacementId = coreJdbc.queryForObject("""
                    INSERT INTO equipment_item(room_id, name) VALUES (?, ?) RETURNING id
                    """, Integer.class, request.room(), request.replacementName());
            if (replacementId == null) {
                throw new IllegalStateException("Не вдалося створити заміну");
            }
        }
        try {
            int inserted = coreJdbc.update("""
                    INSERT INTO equipment_retirement(item_id, replacement_id, room_id, actor_id,
                        reason, request_id)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, request.item(), replacementId, request.room(), actorId, request.reason(),
                    request.requestId());
            if (inserted != 1) {
                throw new IllegalStateException("Не вдалося зберегти виведення");
            }
        } catch (DuplicateKeyException failure) {
            throw new VersionConflictException("Обладнання вже виведено");
        }
        return new RetirementResult(true, request.requestId(), request.item(), replacementId,
                actorId);
    }

    private boolean retirementExists(int item) {
        return Boolean.TRUE.equals(coreJdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM equipment_retirement WHERE item_id = ?)",
                Boolean.class, item));
    }

    private AuditEvent retireEvent(RetirementResult result) {
        return AuditEvent.builder()
                .actor(new AuditEvent.AuditActor(
                        AuditEvent.ActorType.USER, Long.toString(result.actorId()), null, null,
                        Set.of(), null, null))
                .eventClass(EventClass.BUSINESS)
                .module("platform")
                .functionalArea("equipment")
                .action(EquipmentAuditActions.INVENTORY_RETIRE)
                .actionType(ActionType.DISABLE)
                .target(new AuditEvent.AuditTarget(
                        "EquipmentItem", Integer.toString(result.itemId()), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .affectedRecords(1)
                .changes(List.of(new AuditEvent.AuditChange(
                        "status", ChangeType.TRANSITION, DataClass.IDENTIFIER,
                        "ACTIVE", "RETIRED")))
                .source(AuditEvent.AuditSource.API)
                .build();
    }

    private boolean sameCommand(Validated validated, Map<String, Object> row, long actorId) {
        ChangeRequest request = validated.request();
        if (!Objects.equals(actorId, ((Number) row.get("actor_id")).longValue())
                || !validated.reason().equals(row.get("reason"))
                || !Objects.equals(request.reversalOf(), row.get("reversal_of"))
                || !Objects.equals(validated.fromRoom(), row.get("from_room"))
                || ((Number) row.get("to_room")).intValue() != validated.toRoom()) {
            return false;
        }
        if (request.item() == null) {
            return validated.name().equals(row.get("name"));
        }
        return request.item().equals(((Number) row.get("item_id")).intValue());
    }

    private boolean roomExists(int room) {
        return Boolean.TRUE.equals(coreJdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM equipment_room WHERE id = ?)", Boolean.class, room));
    }

    private AuditEvent event(ChangeResult result) {
        return AuditEvent.builder()
                .actor(new AuditEvent.AuditActor(
                        AuditEvent.ActorType.USER, Long.toString(result.actorId()), null, null,
                        Set.of(), null, null))
                .eventClass(EventClass.BUSINESS)
                .module("platform")
                .functionalArea("equipment")
                .action(EquipmentAuditActions.INVENTORY_CHANGE)
                .actionType(ActionType.UPDATE)
                .target(new AuditEvent.AuditTarget(
                        "EquipmentItem", Integer.toString(result.itemId()), null))
                .outcome(AuditEvent.AuditOutcome.SUCCESS)
                .affectedRecords(1)
                .changes(List.of(new AuditEvent.AuditChange(
                        "roomId", ChangeType.TRANSITION, DataClass.IDENTIFIER,
                        result.fromRoom() == null ? null : result.fromRoom().toString(),
                        Integer.toString(result.toRoom()))))
                .source(AuditEvent.AuditSource.API)
                .build();
    }

    private record Validated(ChangeRequest request, String reason, String name, int toRoom,
                             Integer fromRoom, UUID reversalOf) {
    }
}