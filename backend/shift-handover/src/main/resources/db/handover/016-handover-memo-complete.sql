--liquibase formatted sql

--changeset shift-handover:47
--comment Explicit task risks/special considerations from the handover memo.
ALTER TABLE handover_tasks ADD COLUMN risks VARCHAR(2000);
ALTER TABLE handover_task_snapshots ADD COLUMN risks VARCHAR(2000);
--rollback ALTER TABLE handover_task_snapshots DROP COLUMN risks;
--rollback ALTER TABLE handover_tasks DROP COLUMN risks;

--changeset shift-handover:48
--comment In-app no-show escalation to the head of department; acknowledgement is a real visible channel.
CREATE TABLE handover_no_show_escalations (
    id UUID PRIMARY KEY,
    handover_id UUID NOT NULL,
    revision INTEGER NOT NULL,
    expected_doctor_id BIGINT NOT NULL,
    author_id BIGINT NOT NULL,
    reason VARCHAR(500) NOT NULL CHECK (LENGTH(TRIM(reason)) > 0),
    recipient_user_id BIGINT NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'ACKNOWLEDGED', 'FAILED')),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    acknowledged_at TIMESTAMP WITH TIME ZONE,
    acknowledged_by BIGINT,
    FOREIGN KEY (handover_id, revision) REFERENCES handover_revisions(handover_id, revision)
);
CREATE INDEX handover_no_show_escalation_recipient
    ON handover_no_show_escalations (recipient_user_id, status, created_at);
CREATE INDEX handover_no_show_escalation_handover
    ON handover_no_show_escalations (handover_id, revision);
--rollback DROP TABLE handover_no_show_escalations;

--changeset shift-handover:49
--comment Additional huddle metrics use a dedicated append-only table; the legacy table keeps its historical constraint.
CREATE TABLE handover_huddle_attestations (
    id UUID PRIMARY KEY,
    handover_id UUID NOT NULL REFERENCES handovers(id),
    department_id UUID NOT NULL,
    metric_code VARCHAR(64) NOT NULL
        CHECK (metric_code IN ('ICU_PATIENTS', 'TEMPERATURE_OUT_OF_RANGE', 'BP_OUT_OF_RANGE',
            'PAIN_OUT_OF_RANGE', 'OTHER_ATTENTION')),
    metric_value BIGINT NOT NULL CHECK (metric_value >= 0),
    attested_for TIMESTAMP WITH TIME ZONE NOT NULL,
    provenance VARCHAR(1000) NOT NULL CHECK (LENGTH(TRIM(provenance)) > 0),
    reason VARCHAR(1000) NOT NULL CHECK (LENGTH(TRIM(reason)) > 0),
    author_id BIGINT NOT NULL,
    author_role VARCHAR(32) NOT NULL,
    request_key UUID NOT NULL,
    recorded_at TIMESTAMP WITH TIME ZONE NOT NULL,
    UNIQUE (author_id, request_key)
);
CREATE INDEX handover_huddle_attestation_lookup
    ON handover_huddle_attestations (handover_id, metric_code, recorded_at);
--rollback DROP TABLE handover_huddle_attestations;