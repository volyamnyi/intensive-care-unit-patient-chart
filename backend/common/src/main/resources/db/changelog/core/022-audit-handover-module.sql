--liquibase formatted sql

--changeset split-core:24
-- Audit v2 accepts handover as a fifth transport module (epic #329, issue #514).
-- The module CHECK is extended in a new changeset on purpose: core/009 is
-- already applied everywhere, and editing it would change its checksum.
ALTER TABLE audit_events DROP CONSTRAINT ck_audit_events_module;
ALTER TABLE audit_events ADD CONSTRAINT ck_audit_events_module CHECK
    (module IN ('platform', 'icu', 'medication', 'prosthetics', 'handover'));
--rollback ALTER TABLE audit_events DROP CONSTRAINT ck_audit_events_module;
--rollback ALTER TABLE audit_events ADD CONSTRAINT ck_audit_events_module CHECK
--rollback     (module IN ('platform', 'icu', 'medication', 'prosthetics'));