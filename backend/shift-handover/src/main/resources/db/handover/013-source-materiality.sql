--liquibase formatted sql

--changeset shift-handover:40
--comment Explicit clinical-owner materiality rules. No source event is classified by an inferred default.
CREATE TABLE handover_source_materiality_rules (
    source VARCHAR(100) NOT NULL,
    event_type VARCHAR(100) NOT NULL,
    department_id UUID NOT NULL,
    material BOOLEAN NOT NULL,
    approved_by BIGINT NOT NULL,
    approval_reference VARCHAR(500) NOT NULL CHECK (LENGTH(TRIM(approval_reference)) > 0),
    recorded_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (source, event_type, department_id)
);
--rollback DROP TABLE handover_source_materiality_rules;

--changeset shift-handover:41
--comment Append-only history of explicit rule decisions; latest recorded decision is the current policy.
CREATE TABLE handover_source_materiality_decisions (
    id UUID PRIMARY KEY,
    source VARCHAR(100) NOT NULL,
    event_type VARCHAR(100) NOT NULL,
    department_id UUID NOT NULL,
    material BOOLEAN NOT NULL,
    actor_id BIGINT NOT NULL,
    approval_reference VARCHAR(500) NOT NULL CHECK (LENGTH(TRIM(approval_reference)) > 0),
    request_key UUID NOT NULL,
    recorded_at TIMESTAMP WITH TIME ZONE NOT NULL,
    UNIQUE (actor_id, request_key)
);
--rollback DROP TABLE handover_source_materiality_decisions;

--changeset shift-handover:42
--comment Event-time classification provenance; unconfigured rules never become a silent materiality decision.
ALTER TABLE handover_source_events ADD COLUMN materiality_policy VARCHAR(32) NOT NULL DEFAULT 'RULE_NOT_CONFIGURED'
    CHECK (materiality_policy IN ('MATERIAL', 'NOT_MATERIAL', 'RULE_NOT_CONFIGURED', 'PLAN_BASELINE'));
--rollback ALTER TABLE handover_source_events DROP COLUMN materiality_policy;

--changeset shift-handover:43 dbms:postgresql splitStatements:false
--comment Clinical rule decisions are retained, never silently rewritten.
CREATE TRIGGER handover_source_materiality_immutable BEFORE UPDATE OR DELETE ON handover_source_materiality_decisions
    FOR EACH ROW EXECUTE FUNCTION handover_reject_evidence_mutation();
--rollback DROP TRIGGER handover_source_materiality_immutable ON handover_source_materiality_decisions;
