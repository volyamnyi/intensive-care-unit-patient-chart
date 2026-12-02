--liquibase formatted sql

--changeset shift-handover:58
--comment Personal duty confirmation for one side of one shift date; separate from the clinical package.
CREATE TABLE handover_duty_confirmations (
    department_id UUID NOT NULL,
    incoming_date DATE NOT NULL,
    side VARCHAR(16) NOT NULL CHECK (side IN ('OUTGOING', 'INCOMING')),
    actor_id BIGINT NOT NULL CHECK (actor_id > 0),
    actor_role VARCHAR(32) NOT NULL,
    confirmed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    version INTEGER NOT NULL DEFAULT 1 CHECK (version > 0),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    corrected_at TIMESTAMP WITH TIME ZONE,
    corrected_by BIGINT CHECK (corrected_by > 0),
    correction_reason VARCHAR(500),
    PRIMARY KEY (department_id, incoming_date, side),
    CONSTRAINT handover_duty_state_correction CHECK (
        (active = TRUE AND corrected_at IS NULL AND corrected_by IS NULL AND correction_reason IS NULL)
        OR (active = FALSE AND corrected_at IS NOT NULL AND corrected_by IS NOT NULL
            AND correction_reason IS NOT NULL AND LENGTH(TRIM(correction_reason)) > 0))
);
--rollback DROP TABLE handover_duty_confirmations;

--changeset shift-handover:59
--comment Append-only duty events: a correction never deletes the original personal signature.
CREATE TABLE handover_duty_events (
    id UUID PRIMARY KEY,
    department_id UUID NOT NULL,
    incoming_date DATE NOT NULL,
    side VARCHAR(16) NOT NULL CHECK (side IN ('OUTGOING', 'INCOMING')),
    event_type VARCHAR(16) NOT NULL CHECK (event_type IN ('CONFIRM', 'CORRECT')),
    actor_id BIGINT NOT NULL CHECK (actor_id > 0),
    actor_role VARCHAR(32) NOT NULL,
    request_key UUID NOT NULL,
    payload_hash VARCHAR(64) NOT NULL,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL,
    reason VARCHAR(500),
    CONSTRAINT handover_duty_event_once UNIQUE (actor_id, request_key)
);
CREATE INDEX handover_duty_event_day ON handover_duty_events
    (department_id, incoming_date, side, occurred_at);
--rollback DROP INDEX handover_duty_event_day;
--rollback DROP TABLE handover_duty_events;