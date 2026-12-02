--liquibase formatted sql

--changeset shift-handover:56
--comment Calendar date key for one department and one incoming shift date; it carries no signature.
CREATE TABLE handover_days (
    department_id UUID NOT NULL,
    incoming_date DATE NOT NULL,
    PRIMARY KEY (department_id, incoming_date)
);
--rollback DROP TABLE handover_days;

--changeset shift-handover:57
--comment Backfill date keys for handovers that predate the calendar; idempotent by primary key.
INSERT INTO handover_days (department_id, incoming_date)
SELECT h.department_id, h.incoming_date FROM handovers h
WHERE NOT EXISTS (SELECT 1 FROM handover_days d
                  WHERE d.department_id = h.department_id AND d.incoming_date = h.incoming_date);
--rollback DELETE FROM handover_days;