--liquibase formatted sql

--changeset shift-handover:1
--comment Personal department-scoped grants; no automatic role grants or cross-database foreign keys.
CREATE TABLE handover_administrative_grants (
    id UUID PRIMARY KEY,
    user_id BIGINT NOT NULL CHECK (user_id > 0),
    department_id UUID NOT NULL,
    valid_from TIMESTAMP WITH TIME ZONE NOT NULL,
    valid_until TIMESTAMP WITH TIME ZONE NOT NULL,
    granted_by BIGINT NOT NULL CHECK (granted_by > 0),
    grant_reason VARCHAR(500) NOT NULL CHECK (LENGTH(TRIM(grant_reason)) > 0),
    granted_at TIMESTAMP WITH TIME ZONE NOT NULL,
    revoked_at TIMESTAMP WITH TIME ZONE,
    revoked_by BIGINT CHECK (revoked_by > 0),
    revocation_reason VARCHAR(500),
    version INTEGER NOT NULL DEFAULT 0 CHECK (version >= 0),
    CONSTRAINT handover_grant_interval CHECK (valid_until > valid_from),
    CONSTRAINT handover_grant_revocation CHECK (
        (revoked_at IS NULL AND revoked_by IS NULL AND revocation_reason IS NULL)
        OR (revoked_at IS NOT NULL AND revoked_by IS NOT NULL
            AND revocation_reason IS NOT NULL AND LENGTH(TRIM(revocation_reason)) > 0))
);
CREATE INDEX handover_grant_actor_scope ON handover_administrative_grants (user_id, department_id);
--rollback DROP TABLE handover_administrative_grants;

--changeset shift-handover:2
--comment Local durable audit for grants; future relay must not mutate evidence columns.
CREATE TABLE handover_authority_audit (
    id UUID PRIMARY KEY,
    grant_id UUID NOT NULL REFERENCES handover_administrative_grants(id),
    actor_id BIGINT NOT NULL CHECK (actor_id > 0),
    action VARCHAR(16) NOT NULL CHECK (action IN ('GRANTED', 'REVOKED')),
    reason VARCHAR(500) NOT NULL CHECK (LENGTH(TRIM(reason)) > 0),
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT handover_authority_audit_once UNIQUE (grant_id, action)
);
--rollback DROP TABLE handover_authority_audit;
