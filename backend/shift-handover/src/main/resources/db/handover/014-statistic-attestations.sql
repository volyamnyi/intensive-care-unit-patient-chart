--liquibase formatted sql

--changeset shift-handover:44
--comment Explicit manual statistic fallback with real author and provenance; never presented as an automatic source.
CREATE TABLE handover_statistic_attestations (
    id UUID PRIMARY KEY,
    attestation_seq BIGSERIAL,
    handover_id UUID NOT NULL REFERENCES handovers(id),
    department_id UUID NOT NULL,
    metric_code VARCHAR(64) NOT NULL
        CHECK (metric_code IN ('NEW_HOSPITALIZATIONS', 'DISCHARGES', 'ICU_TRANSFERS', 'ACTIVE_INPATIENT_EPISODES')),
    metric_value BIGINT NOT NULL CHECK (metric_value >= 0),
    attested_for TIMESTAMP WITH TIME ZONE NOT NULL,
    provenance VARCHAR(1000) NOT NULL CHECK (LENGTH(TRIM(provenance)) > 0),
    reason VARCHAR(1000) NOT NULL CHECK (LENGTH(TRIM(reason)) > 0),
    author_id BIGINT NOT NULL,
    author_role VARCHAR(32) NOT NULL,
    request_key UUID NOT NULL,
    recorded_at TIMESTAMP WITH TIME ZONE NOT NULL,
    UNIQUE (author_id, request_key)
);
CREATE INDEX handover_statistic_attestation_lookup
    ON handover_statistic_attestations (handover_id, metric_code, recorded_at);
--rollback DROP TABLE handover_statistic_attestations;

--changeset shift-handover:45 dbms:postgresql splitStatements:false
--comment Manual statistic attestations are append-only evidence with a real author.
CREATE TRIGGER handover_statistic_attestations_immutable
    BEFORE UPDATE OR DELETE ON handover_statistic_attestations
    FOR EACH ROW EXECUTE FUNCTION handover_reject_evidence_mutation();
--rollback DROP TRIGGER handover_statistic_attestations_immutable ON handover_statistic_attestations;