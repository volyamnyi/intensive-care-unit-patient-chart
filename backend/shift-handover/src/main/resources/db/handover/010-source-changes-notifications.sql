--liquibase formatted sql

--changeset shift-handover:32
--comment Known material source changes block stale acceptance until explicitly reconciled; per-source watermark rejects older versions.
CREATE TABLE handover_source_watermarks (
    episode_id UUID NOT NULL,
    source VARCHAR(100) NOT NULL,
    event_version BIGINT NOT NULL CHECK (event_version >= 0),
    event_key VARCHAR(500) NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (episode_id, source)
);
CREATE TABLE handover_source_changes (
    id UUID PRIMARY KEY,
    handover_id UUID NOT NULL REFERENCES handovers(id),
    revision INTEGER NOT NULL,
    source_event_id UUID NOT NULL REFERENCES handover_source_events(id),
    episode_id UUID,
    change_type VARCHAR(100) NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('PENDING', 'APPLIED', 'DISMISSED')),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    resolved_at TIMESTAMP WITH TIME ZONE,
    resolved_by BIGINT,
    reason VARCHAR(1000),
    FOREIGN KEY (handover_id, revision) REFERENCES handover_revisions(handover_id, revision),
    UNIQUE (handover_id, revision, source_event_id),
    CHECK (status = 'PENDING' OR (resolved_at IS NOT NULL AND reason IS NOT NULL AND LENGTH(TRIM(reason)) > 0))
);
CREATE INDEX handover_source_change_lookup ON handover_source_changes (handover_id, revision, status, created_at);
--rollback DROP TABLE handover_source_changes;
--rollback DROP TABLE handover_source_watermarks;

--changeset shift-handover:33
--comment Honest local notification processing: attempt counter/error only; DELIVERED requires a configured transport result.
ALTER TABLE handover_notifications ADD COLUMN attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0);
ALTER TABLE handover_notifications ADD COLUMN last_attempt_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE handover_notifications ADD COLUMN last_error VARCHAR(100);
ALTER TABLE handover_notifications ADD COLUMN delivered_at TIMESTAMP WITH TIME ZONE;
--rollback ALTER TABLE handover_notifications DROP COLUMN delivered_at;
--rollback ALTER TABLE handover_notifications DROP COLUMN last_error;
--rollback ALTER TABLE handover_notifications DROP COLUMN last_attempt_at;
--rollback ALTER TABLE handover_notifications DROP COLUMN attempts;

--changeset shift-handover:34
--comment Durable worker claim; a crashed attempt remains explicitly unresolved, never automatically redelivered.
ALTER TABLE handover_notifications ADD COLUMN processing BOOLEAN NOT NULL DEFAULT FALSE;
--rollback ALTER TABLE handover_notifications DROP COLUMN processing;
