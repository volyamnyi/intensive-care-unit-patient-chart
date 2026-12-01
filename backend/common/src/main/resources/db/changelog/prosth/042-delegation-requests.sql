--liquibase formatted sql

--changeset split-prosth:42
ALTER TABLE prosthetics_flow_instances
    ADD COLUMN original_assigned_user_id BIGINT;

--rollback ALTER TABLE prosthetics_flow_instances DROP COLUMN IF EXISTS original_assigned_user_id;

--changeset split-prosth:43
-- Primary owner is inherited from the chain root (decision 2026-12-01). The
-- application historically had no reassignment operation, so copying the
-- current assignee is trustworthy here; unknown stays NULL.
WITH RECURSIVE chain AS (
    SELECT id, id AS root_id
    FROM prosthetics_flow_instances
    WHERE parent_instance_id IS NULL
    UNION ALL
    SELECT child.id, chain.root_id
    FROM prosthetics_flow_instances child
    JOIN chain ON child.parent_instance_id = chain.id
)
UPDATE prosthetics_flow_instances instance
SET original_assigned_user_id = root.assigned_user_id
FROM chain
JOIN prosthetics_flow_instances root ON root.id = chain.root_id
WHERE instance.id = chain.id
  AND instance.original_assigned_user_id IS NULL;

--rollback UPDATE prosthetics_flow_instances SET original_assigned_user_id = NULL;

--changeset split-prosth:44
CREATE TABLE prosthetics_delegation_requests (
    id UUID NOT NULL,
    initiator_user_id BIGINT NOT NULL,
    recipient_user_id BIGINT NOT NULL,
    status VARCHAR(16) NOT NULL,
    force BOOLEAN NOT NULL DEFAULT FALSE,
    reason_text VARCHAR(500),
    request_key UUID NOT NULL,
    fingerprint VARCHAR(64) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    decided_at TIMESTAMPTZ,
    created_at TIMESTAMP NOT NULL,
    created_by BIGINT NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    updated_by BIGINT NOT NULL,
    version INTEGER NOT NULL DEFAULT 0,
    is_deleted BOOLEAN DEFAULT FALSE,
    CONSTRAINT pk_prosthetics_delegation_requests PRIMARY KEY (id),
    CONSTRAINT uq_delegation_request_key UNIQUE (initiator_user_id, request_key),
    CONSTRAINT ck_delegation_request_status CHECK (status IN
        ('PENDING', 'ACCEPTED', 'DECLINED', 'CANCELLED', 'EXPIRED', 'INVALID')),
    CONSTRAINT ck_delegation_request_reason CHECK (reason_text IS NULL OR length(reason_text) <= 500)
);

--rollback DROP TABLE IF EXISTS prosthetics_delegation_requests;

--changeset split-prosth:45
CREATE TABLE prosthetics_delegation_items (
    id UUID NOT NULL,
    request_id UUID NOT NULL,
    instance_id UUID NOT NULL,
    from_user_id BIGINT NOT NULL,
    version_at_proposal INTEGER NOT NULL,
    version_at_decision INTEGER,
    is_pending BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL,
    created_by BIGINT NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    updated_by BIGINT NOT NULL,
    version INTEGER NOT NULL DEFAULT 0,
    is_deleted BOOLEAN DEFAULT FALSE,
    CONSTRAINT pk_prosthetics_delegation_items PRIMARY KEY (id),
    CONSTRAINT fk_delegation_items_request FOREIGN KEY (request_id)
        REFERENCES prosthetics_delegation_requests(id),
    CONSTRAINT fk_delegation_items_instance FOREIGN KEY (instance_id)
        REFERENCES prosthetics_flow_instances(id),
    CONSTRAINT uq_delegation_item UNIQUE (request_id, instance_id)
);

--rollback DROP TABLE IF EXISTS prosthetics_delegation_items;

--changeset split-prosth:46
CREATE UNIQUE INDEX uq_delegation_pending_instance
    ON prosthetics_delegation_items (instance_id)
    WHERE is_pending = TRUE;

CREATE INDEX idx_delegation_requests_recipient_status
    ON prosthetics_delegation_requests (recipient_user_id, status, created_at DESC);

CREATE INDEX idx_delegation_requests_initiator_status
    ON prosthetics_delegation_requests (initiator_user_id, status, created_at DESC);

CREATE INDEX idx_delegation_items_request
    ON prosthetics_delegation_items (request_id);

--rollback DROP INDEX IF EXISTS idx_delegation_items_request;
--rollback DROP INDEX IF EXISTS idx_delegation_requests_initiator_status;
--rollback DROP INDEX IF EXISTS idx_delegation_requests_recipient_status;
--rollback DROP INDEX IF EXISTS uq_delegation_pending_instance;