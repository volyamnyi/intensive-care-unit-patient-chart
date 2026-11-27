--liquibase formatted sql

--changeset shift-handover:9
--comment Optimistic membership updates; no automatic memberships or grants.
ALTER TABLE handover_department_members ADD COLUMN version INTEGER NOT NULL DEFAULT 0 CHECK (version >= 0);
--rollback ALTER TABLE handover_department_members DROP COLUMN version;

--changeset shift-handover:10
--comment Mandatory membership change history, including true actor and before/after authority.
CREATE TABLE handover_membership_audit (
    id UUID PRIMARY KEY,
    department_id UUID NOT NULL,
    user_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL CHECK (actor_id > 0),
    previous_active BOOLEAN,
    previous_manages BOOLEAN,
    active BOOLEAN NOT NULL,
    manages_assignments BOOLEAN NOT NULL,
    version INTEGER NOT NULL CHECK (version >= 0),
    reason VARCHAR(500) NOT NULL CHECK (LENGTH(TRIM(reason)) > 0),
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL,
    FOREIGN KEY (department_id, user_id) REFERENCES handover_department_members(department_id, user_id),
    UNIQUE (department_id, user_id, version)
);
CREATE TABLE handover_authority_commands (
    actor_id BIGINT NOT NULL CHECK (actor_id > 0),
    request_key UUID NOT NULL,
    payload_hash VARCHAR(64) NOT NULL,
    result_id UUID NOT NULL,
    result_version INTEGER NOT NULL CHECK (result_version >= 0),
    PRIMARY KEY (actor_id, request_key)
);
--rollback DROP TABLE handover_authority_commands;
--rollback DROP TABLE handover_membership_audit;

--changeset shift-handover:11 dbms:postgresql
--comment Reuse the PostgreSQL append-only evidence guard for new authority journals.
CREATE TRIGGER handover_membership_audit_immutable BEFORE UPDATE OR DELETE ON handover_membership_audit
    FOR EACH ROW EXECUTE FUNCTION handover_reject_evidence_mutation();
CREATE TRIGGER handover_authority_commands_immutable BEFORE UPDATE OR DELETE ON handover_authority_commands
    FOR EACH ROW EXECUTE FUNCTION handover_reject_evidence_mutation();
--rollback DROP TRIGGER handover_authority_commands_immutable ON handover_authority_commands;
--rollback DROP TRIGGER handover_membership_audit_immutable ON handover_membership_audit;
