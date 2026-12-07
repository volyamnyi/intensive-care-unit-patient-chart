--liquibase formatted sql

--changeset shift-handover:66
-- Transport copy of canonical Audit v2 events for the handover module (issue #514).
-- The same shape as icu/med/prosth outboxes: append-only business fact, relay
-- cursor columns, and a poll index. Writes join the handover business transaction.
CREATE TABLE audit_outbox (
    audit_id UUID PRIMARY KEY,
    payload JSONB NOT NULL,
    payload_hash CHAR(64) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    relay_status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    relay_attempts INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    lease_until TIMESTAMP WITH TIME ZONE,
    delivered_at TIMESTAMP WITH TIME ZONE,
    last_error_code VARCHAR(100),
    CONSTRAINT ck_handover_audit_outbox_status CHECK
        (relay_status IN ('PENDING', 'PROCESSING', 'DELIVERED', 'DEAD')),
    CONSTRAINT ck_handover_audit_outbox_attempts CHECK (relay_attempts >= 0)
);

CREATE INDEX idx_handover_audit_outbox_poll
    ON audit_outbox (relay_status, next_attempt_at, created_at);

--rollback DROP INDEX IF EXISTS idx_handover_audit_outbox_poll;
--rollback DROP TABLE IF EXISTS audit_outbox;