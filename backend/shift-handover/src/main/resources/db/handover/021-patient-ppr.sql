--liquibase formatted sql

--changeset shift-handover:60
--comment Patient-scoped PPR state, independent of a prescription list or a shift (owner Р-06).
CREATE TABLE patient_ppr_state (
    department_id UUID NOT NULL,
    patient_id BIGINT NOT NULL CHECK (patient_id > 0),
    active BOOLEAN NOT NULL,
    comment VARCHAR(500),
    version BIGINT NOT NULL DEFAULT 1 CHECK (version > 0),
    last_actor_id BIGINT NOT NULL CHECK (last_actor_id > 0),
    last_actor_role VARCHAR(32) NOT NULL,
    last_changed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (department_id, patient_id),
    CONSTRAINT patient_ppr_state_comment CHECK (
        active = FALSE OR (comment IS NOT NULL AND LENGTH(TRIM(comment)) > 0))
);
CREATE INDEX patient_ppr_state_active ON patient_ppr_state (department_id, active);
--rollback DROP INDEX patient_ppr_state_active;
--rollback DROP TABLE patient_ppr_state;

--changeset shift-handover:61
--comment Append-only patient PPR history: old and new comment are preserved for every change.
CREATE TABLE patient_ppr_events (
    id UUID PRIMARY KEY,
    department_id UUID NOT NULL,
    patient_id BIGINT NOT NULL CHECK (patient_id > 0),
    version BIGINT NOT NULL CHECK (version > 0),
    event_type VARCHAR(16) NOT NULL CHECK (event_type IN ('SET', 'EDIT', 'CLEAR')),
    old_active BOOLEAN NOT NULL,
    new_active BOOLEAN NOT NULL,
    old_comment VARCHAR(500),
    new_comment VARCHAR(500),
    actor_id BIGINT NOT NULL CHECK (actor_id > 0),
    actor_role VARCHAR(32) NOT NULL,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL,
    request_key UUID NOT NULL,
    payload_hash VARCHAR(64) NOT NULL,
    CONSTRAINT patient_ppr_event_version UNIQUE (department_id, patient_id, version),
    CONSTRAINT patient_ppr_event_replay UNIQUE (actor_id, request_key),
    CONSTRAINT patient_ppr_event_shape CHECK (
        (event_type = 'SET' AND old_active = FALSE AND new_active = TRUE
            AND new_comment IS NOT NULL AND LENGTH(TRIM(new_comment)) > 0)
        OR (event_type = 'EDIT' AND old_active = TRUE AND new_active = TRUE
            AND old_comment IS NOT NULL AND new_comment IS NOT NULL
            AND LENGTH(TRIM(new_comment)) > 0)
        OR (event_type = 'CLEAR' AND old_active = TRUE AND new_active = FALSE
            AND old_comment IS NOT NULL))
);
CREATE INDEX patient_ppr_event_day ON patient_ppr_events (department_id, patient_id, version);
--rollback DROP INDEX patient_ppr_event_day;
--rollback DROP TABLE patient_ppr_events;

--changeset shift-handover:62 dbms:postgresql splitStatements:false
--comment Preserve original patient PPR decisions and personal authorship forever.
CREATE TRIGGER patient_ppr_events_immutable BEFORE UPDATE OR DELETE ON patient_ppr_events
    FOR EACH ROW EXECUTE FUNCTION handover_reject_evidence_mutation();
--rollback DROP TRIGGER patient_ppr_events_immutable ON patient_ppr_events;