--liquibase formatted sql

--changeset shift-handover:37
--comment Explicit episode-scoped manual PPR source state; never inferred from diagnosis or patient demographics.
CREATE TABLE handover_ppr_flags (
    episode_id UUID PRIMARY KEY,
    department_id UUID NOT NULL,
    patient_id BIGINT NOT NULL,
    hospitalization_id UUID,
    episode_version INTEGER NOT NULL,
    episode_status VARCHAR(32) NOT NULL,
    ward VARCHAR(255),
    bed VARCHAR(255),
    active BOOLEAN,
    source_version BIGINT NOT NULL DEFAULT 0,
    reason VARCHAR(500),
    actor_id BIGINT,
    recorded_at TIMESTAMP WITH TIME ZONE,
    CHECK (source_version >= 0)
);
CREATE INDEX handover_ppr_department ON handover_ppr_flags (department_id, active);
--rollback DROP TABLE handover_ppr_flags;

--changeset shift-handover:38
--comment Actor-scoped exact request replay and append-only PPR history.
CREATE TABLE handover_ppr_events (
    id UUID PRIMARY KEY,
    episode_id UUID NOT NULL REFERENCES handover_ppr_flags(episode_id),
    department_id UUID NOT NULL,
    source_version BIGINT NOT NULL,
    active BOOLEAN NOT NULL,
    reason VARCHAR(500) NOT NULL CHECK (LENGTH(TRIM(reason)) > 0),
    actor_id BIGINT NOT NULL,
    request_key UUID NOT NULL,
    payload_hash VARCHAR(64) NOT NULL,
    recorded_at TIMESTAMP WITH TIME ZONE NOT NULL,
    UNIQUE (episode_id, source_version),
    UNIQUE (actor_id, request_key)
);
--rollback DROP TABLE handover_ppr_events;

--changeset shift-handover:39 dbms:postgresql splitStatements:false
--comment Preserve original PPR decisions, source versions and personal authorship.
CREATE TRIGGER handover_ppr_events_immutable BEFORE UPDATE OR DELETE ON handover_ppr_events
    FOR EACH ROW EXECUTE FUNCTION handover_reject_evidence_mutation();
--rollback DROP TRIGGER handover_ppr_events_immutable ON handover_ppr_events;
