--liquibase formatted sql

--changeset shift-handover:50
--comment Link the handover department registry to the real MIS department of the prescription list.
ALTER TABLE handover_departments ADD COLUMN mis_department_id BIGINT;
CREATE UNIQUE INDEX handover_departments_mis_id ON handover_departments (mis_department_id);
UPDATE handover_departments SET mis_department_id = 19 WHERE parent_name IS NULL AND name = 'Хірургія';
-- ICU is a local subdepartment, not a MIS department. Do not invent a MIS id for it.
-- An administrator must explicitly map it only if a real MIS department exists.
UPDATE handover_departments SET mis_department_id = 37 WHERE parent_name IS NULL AND name = 'Реабілітація';
--rollback DROP INDEX handover_departments_mis_id;
--rollback ALTER TABLE handover_departments DROP COLUMN mis_department_id;

--changeset shift-handover:51
--comment Handover cards can reference an active prescription list instead of an ICU episode.
ALTER TABLE handover_patient_snapshots ADD COLUMN prescription_list_id UUID;
ALTER TABLE handover_patient_snapshots ADD COLUMN prescription_snapshot VARCHAR(50000);
ALTER TABLE handover_patient_snapshots ADD COLUMN prescription_list_version INTEGER;
ALTER TABLE handover_patient_snapshots ALTER COLUMN episode_id DROP NOT NULL;
CREATE INDEX handover_snapshot_prescription_list ON handover_patient_snapshots (prescription_list_id);
--rollback DROP INDEX handover_snapshot_prescription_list;
--rollback ALTER TABLE handover_patient_snapshots ALTER COLUMN episode_id SET NOT NULL;
--rollback ALTER TABLE handover_patient_snapshots DROP COLUMN prescription_list_version;
--rollback ALTER TABLE handover_patient_snapshots DROP COLUMN prescription_snapshot;
--rollback ALTER TABLE handover_patient_snapshots DROP COLUMN prescription_list_id;

--changeset shift-handover:52
--comment Explicit list-scoped PPR source state; a list is the handover unit, not an ICU episode.
CREATE TABLE handover_list_ppr_flags (
    prescription_list_id UUID PRIMARY KEY,
    department_id UUID NOT NULL,
    patient_id BIGINT NOT NULL,
    document_name VARCHAR(500),
    list_version INTEGER NOT NULL,
    status VARCHAR(32) NOT NULL,
    active BOOLEAN,
    source_version BIGINT NOT NULL DEFAULT 0,
    reason VARCHAR(500),
    actor_id BIGINT,
    recorded_at TIMESTAMP WITH TIME ZONE,
    CHECK (source_version >= 0)
);
CREATE INDEX handover_list_ppr_department ON handover_list_ppr_flags (department_id, active);
--rollback DROP TABLE handover_list_ppr_flags;

--changeset shift-handover:53
--comment Append-only list PPR history with exact request replay.
CREATE TABLE handover_list_ppr_events (
    id UUID PRIMARY KEY,
    prescription_list_id UUID NOT NULL REFERENCES handover_list_ppr_flags(prescription_list_id),
    department_id UUID NOT NULL,
    source_version BIGINT NOT NULL,
    active BOOLEAN NOT NULL,
    reason VARCHAR(500) NOT NULL CHECK (LENGTH(TRIM(reason)) > 0),
    actor_id BIGINT NOT NULL,
    request_key UUID NOT NULL,
    payload_hash VARCHAR(64) NOT NULL,
    recorded_at TIMESTAMP WITH TIME ZONE NOT NULL,
    UNIQUE (prescription_list_id, source_version),
    UNIQUE (actor_id, request_key)
);
--rollback DROP TABLE handover_list_ppr_events;

--changeset shift-handover:54
--comment Tasks can point to a prescription list instead of an ICU episode.
ALTER TABLE handover_tasks ADD COLUMN prescription_list_id UUID;
ALTER TABLE handover_task_snapshots ADD COLUMN prescription_list_id UUID;
--rollback ALTER TABLE handover_task_snapshots DROP COLUMN prescription_list_id;
--rollback ALTER TABLE handover_tasks DROP COLUMN prescription_list_id;