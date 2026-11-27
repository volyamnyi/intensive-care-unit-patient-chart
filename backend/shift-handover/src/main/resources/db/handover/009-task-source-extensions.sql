--liquibase formatted sql

--changeset shift-handover:27
--comment Source event ledger: stable event key/version, event/received time, correction/cancellation, duplicate/late data.
CREATE TABLE handover_source_events (
    id UUID PRIMARY KEY,
    source VARCHAR(100) NOT NULL,
    event_key VARCHAR(500) NOT NULL,
    source_event_id VARCHAR(500),
    event_version BIGINT NOT NULL CHECK (event_version >= 0),
    event_type VARCHAR(100) NOT NULL,
    handover_id UUID REFERENCES handovers(id),
    episode_id UUID,
    patient_id BIGINT,
    event_time TIMESTAMP WITH TIME ZONE,
    received_at TIMESTAMP WITH TIME ZONE NOT NULL,
    author_id BIGINT,
    author_name VARCHAR(500),
    reason VARCHAR(1000),
    correlation_id VARCHAR(500),
    cancellation_of VARCHAR(500),
    correction_of VARCHAR(500),
    late BOOLEAN NOT NULL DEFAULT FALSE,
    status VARCHAR(32) NOT NULL CHECK (status IN ('RECEIVED','APPLIED','REJECTED','UNKNOWN','UNAVAILABLE','CANCELLED','CORRECTED')),
    payload VARCHAR(20000) NOT NULL DEFAULT '',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    UNIQUE (source, event_key),
    UNIQUE (source, source_event_id, event_version)
);
CREATE INDEX handover_source_event_lookup ON handover_source_events (handover_id, episode_id, received_at, id);
--rollback DROP TABLE handover_source_events;

--changeset shift-handover:28
--comment Stable shared task identity separate from immutable task snapshots; no auto completion.
CREATE TABLE handover_tasks (
    task_id UUID PRIMARY KEY,
    handover_id UUID REFERENCES handovers(id),
    episode_id UUID,
    patient_id BIGINT,
    source VARCHAR(100) NOT NULL,
    action VARCHAR(2000) NOT NULL,
    due_at TIMESTAMP WITH TIME ZONE,
    due_condition VARCHAR(1000),
    responsible VARCHAR(500),
    status VARCHAR(16) NOT NULL CHECK (status IN ('SCHEDULED','IN_PROGRESS','COMPLETED','CANCELLED','UNKNOWN')),
    reason VARCHAR(1000),
    source_event_id UUID REFERENCES handover_source_events(id),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CHECK (responsible IS NOT NULL OR status = 'UNKNOWN'),
    CHECK (status <> 'CANCELLED' OR reason IS NOT NULL)
);
CREATE INDEX handover_task_parent ON handover_tasks (handover_id, status, due_at, task_id);
--rollback DROP TABLE handover_tasks;

--changeset shift-handover:29
--comment Frozen task snapshot linked to original handover/revision; live task state not rewritten.
CREATE TABLE handover_task_snapshots (
    handover_id UUID NOT NULL,
    revision INTEGER NOT NULL,
    task_id UUID NOT NULL REFERENCES handover_tasks(task_id),
    patient_id BIGINT,
    episode_id UUID,
    source VARCHAR(100) NOT NULL,
    action VARCHAR(2000) NOT NULL,
    due_at TIMESTAMP WITH TIME ZONE,
    due_condition VARCHAR(1000),
    responsible VARCHAR(500),
    status VARCHAR(16) NOT NULL,
    reason VARCHAR(1000),
    task_version BIGINT NOT NULL,
    snapshot_json VARCHAR(20000) NOT NULL DEFAULT '',
    FOREIGN KEY (handover_id, revision) REFERENCES handover_revisions(handover_id, revision),
    PRIMARY KEY (handover_id, revision, task_id)
);
--rollback DROP TABLE handover_task_snapshots;

--changeset shift-handover:30
--comment Next-shift link preserves original identity and stable task IDs; no old recipient/status rewriting.
CREATE TABLE handover_next_links (
    id UUID PRIMARY KEY,
    original_handover_id UUID NOT NULL REFERENCES handovers(id),
    original_revision INTEGER NOT NULL,
    next_handover_id UUID NOT NULL REFERENCES handovers(id),
    assignment_epoch INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    reason VARCHAR(500) NOT NULL,
    UNIQUE (original_handover_id, original_revision, next_handover_id),
    CHECK (original_handover_id <> next_handover_id)
);
CREATE TABLE handover_next_tasks (
    next_link_id UUID NOT NULL REFERENCES handover_next_links(id),
    task_id UUID NOT NULL REFERENCES handover_tasks(task_id),
    PRIMARY KEY (next_link_id, task_id)
);
--rollback DROP TABLE handover_next_tasks;
--rollback DROP TABLE handover_next_links;

--changeset shift-handover:31 dbms:postgresql splitStatements:false
CREATE TRIGGER handover_task_snapshots_immutable BEFORE UPDATE OR DELETE ON handover_task_snapshots
    FOR EACH ROW EXECUTE FUNCTION handover_reject_evidence_mutation();
CREATE TRIGGER handover_next_links_immutable BEFORE UPDATE OR DELETE ON handover_next_links
    FOR EACH ROW EXECUTE FUNCTION handover_reject_evidence_mutation();
CREATE TRIGGER handover_next_tasks_immutable BEFORE UPDATE OR DELETE ON handover_next_tasks
    FOR EACH ROW EXECUTE FUNCTION handover_reject_evidence_mutation();
CREATE TRIGGER handover_source_events_immutable BEFORE UPDATE OR DELETE ON handover_source_events
    FOR EACH ROW EXECUTE FUNCTION handover_reject_evidence_mutation();
--rollback DROP TRIGGER handover_source_events_immutable ON handover_source_events;
--rollback DROP TRIGGER handover_next_tasks_immutable ON handover_next_tasks;
--rollback DROP TRIGGER handover_next_links_immutable ON handover_next_links;
--rollback DROP TRIGGER handover_task_snapshots_immutable ON handover_task_snapshots;
