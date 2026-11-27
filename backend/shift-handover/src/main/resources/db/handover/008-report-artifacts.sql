--liquibase formatted sql

--changeset shift-handover:24
--comment Immutable, concrete-revision PDF artifact, actual author, source manifest, SHA-256 and print history.
CREATE TABLE handover_reports (
    id UUID PRIMARY KEY,
    handover_id UUID NOT NULL,
    revision INTEGER NOT NULL,
    original_revision INTEGER NOT NULL,
    actor_id BIGINT NOT NULL CHECK (actor_id > 0),
    actor_role VARCHAR(32) NOT NULL,
    request_key UUID NOT NULL,
    payload_hash VARCHAR(64) NOT NULL,
    file_name VARCHAR(100) NOT NULL,
    content_type VARCHAR(100) NOT NULL,
    pdf BYTEA NOT NULL,
    pdf_length BIGINT NOT NULL CHECK (pdf_length > 0),
    sha256 VARCHAR(64) NOT NULL CHECK (LENGTH(sha256) = 64),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    event_id UUID NOT NULL REFERENCES handover_events(id),
    FOREIGN KEY (handover_id, revision) REFERENCES handover_revisions(handover_id, revision),
    UNIQUE (handover_id, id),
    UNIQUE (handover_id, actor_id, request_key)
);
CREATE INDEX handover_report_history ON handover_reports (handover_id, created_at, id);
--rollback DROP TABLE handover_reports;

--changeset shift-handover:25
--comment Explicit included amendments only; no automatic latest/draft/submitted inclusion.
CREATE TABLE handover_report_amendments (
    report_id UUID NOT NULL REFERENCES handover_reports(id),
    amendment_id UUID NOT NULL REFERENCES handover_amendments(id),
    position INTEGER NOT NULL CHECK (position >= 0),
    PRIMARY KEY (report_id, amendment_id),
    UNIQUE (report_id, position)
);
--rollback DROP TABLE handover_report_amendments;

--changeset shift-handover:26 dbms:postgresql splitStatements:false
--comment Artifact bytes, source manifest, author, time, hash and print history cannot be rewritten.
CREATE TRIGGER handover_reports_immutable BEFORE UPDATE OR DELETE ON handover_reports
    FOR EACH ROW EXECUTE FUNCTION handover_reject_evidence_mutation();
CREATE TRIGGER handover_report_amendments_immutable BEFORE UPDATE OR DELETE ON handover_report_amendments
    FOR EACH ROW EXECUTE FUNCTION handover_reject_evidence_mutation();
--rollback DROP TRIGGER handover_report_amendments_immutable ON handover_report_amendments;
--rollback DROP TRIGGER handover_reports_immutable ON handover_reports;
