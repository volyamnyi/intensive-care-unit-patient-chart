--liquibase formatted sql

--changeset shift-handover:16
--comment Separate amendment lifecycle; no update of the accepted parent aggregate or revision.
CREATE TABLE handover_amendments (
    id UUID PRIMARY KEY,
    handover_id UUID NOT NULL,
    original_revision INTEGER NOT NULL CHECK (original_revision > 0),
    version INTEGER NOT NULL DEFAULT 0 CHECK (version >= 0),
    status VARCHAR(16) NOT NULL CHECK (status IN ('DRAFT', 'SUBMITTED', 'ACKNOWLEDGED')),
    author_id BIGINT NOT NULL CHECK (author_id > 0),
    author_role VARCHAR(32) NOT NULL CHECK (author_role IN ('DOCTOR', 'HEAD_OF_DEPARTMENT')),
    responsible_doctor_id BIGINT NOT NULL CHECK (responsible_doctor_id > 0),
    reason VARCHAR(500) NOT NULL CHECK (LENGTH(TRIM(reason)) > 0),
    content VARCHAR(20000) NOT NULL CHECK (LENGTH(TRIM(content)) > 0),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    submitted_at TIMESTAMP WITH TIME ZONE,
    acknowledged_by BIGINT,
    acknowledged_role VARCHAR(32),
    acknowledged_at TIMESTAMP WITH TIME ZONE,
    FOREIGN KEY (handover_id, original_revision) REFERENCES handover_revisions(handover_id, revision),
    UNIQUE (handover_id, id),
    CHECK (responsible_doctor_id <> author_id),
    CHECK (
        (status = 'DRAFT' AND submitted_at IS NULL AND acknowledged_by IS NULL
            AND acknowledged_role IS NULL AND acknowledged_at IS NULL)
        OR (status = 'SUBMITTED' AND submitted_at IS NOT NULL AND acknowledged_by IS NULL
            AND acknowledged_role IS NULL AND acknowledged_at IS NULL)
        OR (status = 'ACKNOWLEDGED' AND submitted_at IS NOT NULL AND acknowledged_by IS NOT NULL
            AND acknowledged_by = responsible_doctor_id
            AND acknowledged_role IN ('DOCTOR', 'HEAD_OF_DEPARTMENT') AND acknowledged_at IS NOT NULL)
    )
);
CREATE INDEX handover_amendment_parent ON handover_amendments (handover_id, created_at, id);
--rollback DROP TABLE handover_amendments;

--changeset shift-handover:17
--comment Durable amendment replay and protected clinical before/after history linked to mandatory events.
CREATE TABLE handover_amendment_commands (
    handover_id UUID NOT NULL REFERENCES handovers(id),
    actor_id BIGINT NOT NULL CHECK (actor_id > 0),
    request_key UUID NOT NULL,
    payload_hash VARCHAR(64) NOT NULL,
    amendment_id UUID NOT NULL,
    result_version INTEGER NOT NULL CHECK (result_version >= 0),
    result_status VARCHAR(16) NOT NULL,
    PRIMARY KEY (handover_id, actor_id, request_key),
    FOREIGN KEY (handover_id, amendment_id) REFERENCES handover_amendments(handover_id, id)
);
CREATE TABLE handover_amendment_history (
    event_id UUID PRIMARY KEY REFERENCES handover_events(id),
    amendment_id UUID NOT NULL REFERENCES handover_amendments(id),
    version INTEGER NOT NULL CHECK (version >= 0),
    status VARCHAR(16) NOT NULL,
    previous_responsible BIGINT,
    responsible BIGINT NOT NULL,
    previous_content VARCHAR(20000),
    content VARCHAR(20000),
    UNIQUE (amendment_id, version)
);
--rollback DROP TABLE handover_amendment_history;
--rollback DROP TABLE handover_amendment_commands;

--changeset shift-handover:18 dbms:postgresql splitStatements:false
--comment Freeze submitted amendment text and preserve acknowledged evidence and replay/history.
CREATE TRIGGER handover_amendment_commands_immutable BEFORE UPDATE OR DELETE ON handover_amendment_commands
    FOR EACH ROW EXECUTE FUNCTION handover_reject_evidence_mutation();
CREATE TRIGGER handover_amendment_history_immutable BEFORE UPDATE OR DELETE ON handover_amendment_history
    FOR EACH ROW EXECUTE FUNCTION handover_reject_evidence_mutation();
CREATE FUNCTION handover_protect_amendment() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'Handover amendments cannot be deleted' USING ERRCODE = '23514';
    END IF;
    IF OLD.status = 'ACKNOWLEDGED' OR ROW(NEW.id, NEW.handover_id, NEW.original_revision,
        NEW.author_id, NEW.author_role, NEW.created_at) IS DISTINCT FROM
        ROW(OLD.id, OLD.handover_id, OLD.original_revision, OLD.author_id, OLD.author_role, OLD.created_at) THEN
        RAISE EXCEPTION 'Handover amendment evidence is immutable' USING ERRCODE = '23514';
    END IF;
    IF OLD.status = 'SUBMITTED' AND (NEW.status NOT IN ('SUBMITTED', 'ACKNOWLEDGED')
        OR NEW.content IS DISTINCT FROM OLD.content OR NEW.reason IS DISTINCT FROM OLD.reason
        OR NEW.submitted_at IS DISTINCT FROM OLD.submitted_at) THEN
        RAISE EXCEPTION 'Submitted amendment text is immutable' USING ERRCODE = '23514';
    END IF;
    IF OLD.status = 'DRAFT' AND NEW.status NOT IN ('DRAFT', 'SUBMITTED') THEN
        RAISE EXCEPTION 'Invalid amendment transition' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER handover_amendment_lifecycle BEFORE UPDATE OR DELETE ON handover_amendments
    FOR EACH ROW EXECUTE FUNCTION handover_protect_amendment();
--rollback DROP TRIGGER handover_amendment_lifecycle ON handover_amendments;
--rollback DROP FUNCTION handover_protect_amendment();
--rollback DROP TRIGGER handover_amendment_history_immutable ON handover_amendment_history;
--rollback DROP TRIGGER handover_amendment_commands_immutable ON handover_amendment_commands;
