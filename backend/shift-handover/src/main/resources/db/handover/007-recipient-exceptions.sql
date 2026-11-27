--liquibase formatted sql

--changeset shift-handover:19
--comment Preserve original scheduled recipient while separately tracking current responsibility.
ALTER TABLE handovers ADD COLUMN current_incoming_doctor_id BIGINT CHECK (current_incoming_doctor_id > 0);
ALTER TABLE handovers ADD COLUMN assignment_epoch INTEGER NOT NULL DEFAULT 0 CHECK (assignment_epoch >= 0);
ALTER TABLE handovers ADD COLUMN no_show BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE handovers ADD CONSTRAINT handover_recipient_epoch_consistency CHECK
    ((assignment_epoch = 0 AND current_incoming_doctor_id IS NULL)
     OR (assignment_epoch > 0 AND current_incoming_doctor_id IS NOT NULL));
ALTER TABLE handovers ADD CONSTRAINT handover_current_recipient_distinct CHECK
    (current_incoming_doctor_id IS NULL OR current_incoming_doctor_id <> outgoing_doctor_id);
ALTER TABLE handovers ADD CONSTRAINT handover_no_show_unresolved CHECK
    (no_show = FALSE OR status <> 'COMPLETED');
--rollback ALTER TABLE handovers DROP CONSTRAINT handover_no_show_unresolved;
--rollback ALTER TABLE handovers DROP CONSTRAINT handover_current_recipient_distinct;
--rollback ALTER TABLE handovers DROP CONSTRAINT handover_recipient_epoch_consistency;
--rollback ALTER TABLE handovers DROP COLUMN no_show;
--rollback ALTER TABLE handovers DROP COLUMN assignment_epoch;
--rollback ALTER TABLE handovers DROP COLUMN current_incoming_doctor_id;

--changeset shift-handover:20
--comment Immutable no-show/assignment evidence linked to canonical local event and notification IDs.
CREATE TABLE handover_no_show_events (
    id UUID PRIMARY KEY REFERENCES handover_events(id),
    handover_id UUID NOT NULL,
    revision INTEGER NOT NULL,
    assignment_epoch INTEGER NOT NULL CHECK (assignment_epoch >= 0),
    expected_doctor_id BIGINT NOT NULL CHECK (expected_doctor_id > 0),
    FOREIGN KEY (handover_id, revision) REFERENCES handover_revisions(handover_id, revision),
    UNIQUE (handover_id, revision, assignment_epoch)
);
CREATE TABLE handover_recipient_assignments (
    id UUID PRIMARY KEY REFERENCES handover_events(id),
    handover_id UUID NOT NULL,
    revision INTEGER NOT NULL,
    assignment_epoch INTEGER NOT NULL CHECK (assignment_epoch > 0),
    previous_doctor_id BIGINT NOT NULL CHECK (previous_doctor_id > 0),
    doctor_id BIGINT NOT NULL CHECK (doctor_id > 0),
    resolves_no_show_id UUID UNIQUE REFERENCES handover_no_show_events(id),
    FOREIGN KEY (handover_id, revision) REFERENCES handover_revisions(handover_id, revision),
    UNIQUE (handover_id, assignment_epoch),
    CHECK (doctor_id <> previous_doctor_id)
);
--rollback DROP TABLE handover_recipient_assignments;
--rollback DROP TABLE handover_no_show_events;

--changeset shift-handover:21
--comment Recipient-scoped review/ack context; keep legacy immutable acknowledgements for historical compatibility.
ALTER TABLE handover_patient_reviews ADD COLUMN assignment_epoch INTEGER NOT NULL DEFAULT 0 CHECK (assignment_epoch >= 0);
CREATE TABLE handover_recipient_source_acks (
    id UUID PRIMARY KEY,
    handover_id UUID NOT NULL,
    revision INTEGER NOT NULL,
    attestation_id UUID NOT NULL,
    actor_id BIGINT NOT NULL CHECK (actor_id > 0),
    assignment_epoch INTEGER NOT NULL CHECK (assignment_epoch >= 0),
    acknowledged_at TIMESTAMP WITH TIME ZONE NOT NULL,
    FOREIGN KEY (handover_id, revision, attestation_id)
        REFERENCES handover_source_attestations(handover_id, revision, id),
    UNIQUE (attestation_id, actor_id, assignment_epoch)
);
--rollback DROP TABLE handover_recipient_source_acks;
--rollback ALTER TABLE handover_patient_reviews DROP COLUMN assignment_epoch;

--changeset shift-handover:22
--comment Preserve previous valid acknowledgements at initial responsibility epoch without rewriting legacy evidence.
INSERT INTO handover_recipient_source_acks
    (id, handover_id, revision, attestation_id, actor_id, assignment_epoch, acknowledged_at)
SELECT s.id, s.handover_id, s.revision, s.attestation_id, s.actor_id, 0, s.acknowledged_at
FROM handover_source_acknowledgements s
WHERE NOT EXISTS (SELECT 1 FROM handover_recipient_source_acks n WHERE n.id = s.id);
--rollback DELETE FROM handover_recipient_source_acks WHERE assignment_epoch = 0 AND id IN (SELECT id FROM handover_source_acknowledgements);

--changeset shift-handover:23 dbms:postgresql
--comment Operational history and recipient acknowledgements cannot be rewritten through application DML.
CREATE TRIGGER handover_no_show_immutable BEFORE UPDATE OR DELETE ON handover_no_show_events
    FOR EACH ROW EXECUTE FUNCTION handover_reject_evidence_mutation();
CREATE TRIGGER handover_recipient_assignment_immutable BEFORE UPDATE OR DELETE ON handover_recipient_assignments
    FOR EACH ROW EXECUTE FUNCTION handover_reject_evidence_mutation();
CREATE TRIGGER handover_recipient_source_acks_immutable BEFORE UPDATE OR DELETE ON handover_recipient_source_acks
    FOR EACH ROW EXECUTE FUNCTION handover_reject_evidence_mutation();
--rollback DROP TRIGGER handover_recipient_source_acks_immutable ON handover_recipient_source_acks;
--rollback DROP TRIGGER handover_recipient_assignment_immutable ON handover_recipient_assignments;
--rollback DROP TRIGGER handover_no_show_immutable ON handover_no_show_events;
