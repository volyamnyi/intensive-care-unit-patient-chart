--liquibase formatted sql

--changeset shift-handover:64
--comment Personally assigned doctors are the source of truth after doctor-assignment administration was removed.
INSERT INTO handover_department_members (department_id, user_id, active, manages_assignments, version)
SELECT DISTINCT h.department_id, h.outgoing_doctor_id, TRUE, TRUE, 0
FROM handovers h
WHERE NOT EXISTS (SELECT 1 FROM handover_department_members m
    WHERE m.department_id = h.department_id AND m.user_id = h.outgoing_doctor_id);
INSERT INTO handover_department_members (department_id, user_id, active, manages_assignments, version)
SELECT DISTINCT h.department_id, COALESCE(h.current_incoming_doctor_id, h.incoming_doctor_id), TRUE, FALSE, 0
FROM handovers h
WHERE NOT EXISTS (SELECT 1 FROM handover_department_members m
    WHERE m.department_id = h.department_id
      AND m.user_id = COALESCE(h.current_incoming_doctor_id, h.incoming_doctor_id));
--rollback SELECT 1;