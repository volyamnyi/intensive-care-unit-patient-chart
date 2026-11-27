--liquibase formatted sql

--changeset shift-handover:12
--comment Explicit versioned manual patient content, with identity obtained from the ICU read contract.
ALTER TABLE handovers ADD COLUMN content_version INTEGER NOT NULL DEFAULT 0 CHECK (content_version >= 0);
CREATE TABLE handover_patient_snapshots (
    id UUID PRIMARY KEY,
    handover_id UUID NOT NULL,
    revision INTEGER NOT NULL,
    episode_id UUID NOT NULL,
    patient_id BIGINT NOT NULL CHECK (patient_id > 0),
    department_id UUID NOT NULL,
    hospitalization_id UUID,
    episode_version INTEGER NOT NULL,
    episode_status VARCHAR(32) NOT NULL,
    ward VARCHAR(50),
    bed VARCHAR(20),
    inclusion_reason VARCHAR(500) NOT NULL CHECK (LENGTH(TRIM(inclusion_reason)) > 0),
    content VARCHAR(50000) NOT NULL,
    FOREIGN KEY (handover_id, revision) REFERENCES handover_revisions(handover_id, revision),
    UNIQUE (handover_id, revision, episode_id)
);
--rollback DROP TABLE handover_patient_snapshots;
--rollback ALTER TABLE handovers DROP COLUMN content_version;

--changeset shift-handover:13
--comment Explicit clinical attestation of manual fallback, not an automatic source watermark.
CREATE TABLE handover_source_attestations (
    id UUID PRIMARY KEY,
    handover_id UUID NOT NULL,
    revision INTEGER NOT NULL,
    content_version INTEGER NOT NULL,
    actor_id BIGINT NOT NULL CHECK (actor_id > 0),
    reason VARCHAR(500) NOT NULL CHECK (LENGTH(TRIM(reason)) > 0),
    provenance VARCHAR(2000) NOT NULL CHECK (LENGTH(TRIM(provenance)) > 0),
    attested_at TIMESTAMP WITH TIME ZONE NOT NULL,
    FOREIGN KEY (handover_id, revision) REFERENCES handover_revisions(handover_id, revision),
    UNIQUE (handover_id, revision, id)
);
ALTER TABLE handovers ADD COLUMN source_attestation_id UUID;
ALTER TABLE handover_revisions ADD COLUMN source_attestation_id UUID;
ALTER TABLE handovers ADD CONSTRAINT handover_current_source_scope
    FOREIGN KEY (id, revision, source_attestation_id) REFERENCES handover_source_attestations(handover_id, revision, id);
ALTER TABLE handover_revisions ADD CONSTRAINT handover_frozen_source_scope
    FOREIGN KEY (handover_id, revision, source_attestation_id) REFERENCES handover_source_attestations(handover_id, revision, id);
CREATE TABLE handover_source_acknowledgements (
    id UUID PRIMARY KEY,
    handover_id UUID NOT NULL,
    revision INTEGER NOT NULL,
    attestation_id UUID NOT NULL,
    actor_id BIGINT NOT NULL CHECK (actor_id > 0),
    acknowledged_at TIMESTAMP WITH TIME ZONE NOT NULL,
    FOREIGN KEY (handover_id, revision, attestation_id)
        REFERENCES handover_source_attestations(handover_id, revision, id),
    UNIQUE (attestation_id, actor_id)
);
--rollback DROP TABLE handover_source_acknowledgements;
--rollback ALTER TABLE handover_revisions DROP CONSTRAINT handover_frozen_source_scope;
--rollback ALTER TABLE handovers DROP CONSTRAINT handover_current_source_scope;
--rollback ALTER TABLE handover_revisions DROP COLUMN source_attestation_id;
--rollback ALTER TABLE handovers DROP COLUMN source_attestation_id;
--rollback DROP TABLE handover_source_attestations;

--changeset shift-handover:14
--comment Append-only explicit review events, scoped to the actual actor and patient snapshot.
CREATE TABLE handover_patient_reviews (
    id UUID PRIMARY KEY,
    snapshot_id UUID NOT NULL REFERENCES handover_patient_snapshots(id),
    actor_id BIGINT NOT NULL CHECK (actor_id > 0),
    reviewed BOOLEAN NOT NULL,
    aggregate_version INTEGER NOT NULL,
    recorded_at TIMESTAMP WITH TIME ZONE NOT NULL,
    UNIQUE (snapshot_id, actor_id, aggregate_version)
);
--rollback DROP TABLE handover_patient_reviews;

--changeset shift-handover:15 dbms:postgresql splitStatements:false
--comment Retain immutable clinical evidence and protect submitted card content.
CREATE TRIGGER handover_source_attestations_immutable BEFORE UPDATE OR DELETE ON handover_source_attestations
    FOR EACH ROW EXECUTE FUNCTION handover_reject_evidence_mutation();
CREATE TRIGGER handover_source_acknowledgements_immutable BEFORE UPDATE OR DELETE ON handover_source_acknowledgements
    FOR EACH ROW EXECUTE FUNCTION handover_reject_evidence_mutation();
CREATE TRIGGER handover_patient_reviews_immutable BEFORE UPDATE OR DELETE ON handover_patient_reviews
    FOR EACH ROW EXECUTE FUNCTION handover_reject_evidence_mutation();
CREATE FUNCTION handover_protect_patient_snapshot() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF EXISTS (SELECT 1 FROM handover_revisions
            WHERE handover_id = NEW.handover_id AND revision = NEW.revision AND frozen_at IS NOT NULL) THEN
            RAISE EXCEPTION 'Submitted patient snapshot is immutable' USING ERRCODE = '23514';
        END IF;
        RETURN NEW;
    END IF;
    IF EXISTS (SELECT 1 FROM handover_revisions
        WHERE handover_id = OLD.handover_id AND revision = OLD.revision AND frozen_at IS NOT NULL) THEN
        RAISE EXCEPTION 'Submitted patient snapshot is immutable' USING ERRCODE = '23514';
    END IF;
    IF TG_OP = 'DELETE' THEN RETURN OLD; END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER handover_patient_snapshot_frozen BEFORE INSERT OR UPDATE OR DELETE ON handover_patient_snapshots
    FOR EACH ROW EXECUTE FUNCTION handover_protect_patient_snapshot();
--rollback DROP TRIGGER handover_patient_snapshot_frozen ON handover_patient_snapshots;
--rollback DROP FUNCTION handover_protect_patient_snapshot();
--rollback DROP TRIGGER handover_patient_reviews_immutable ON handover_patient_reviews;
--rollback DROP TRIGGER handover_source_acknowledgements_immutable ON handover_source_acknowledgements;
--rollback DROP TRIGGER handover_source_attestations_immutable ON handover_source_attestations;
