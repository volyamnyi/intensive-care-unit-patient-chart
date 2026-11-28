--liquibase formatted sql

--changeset shift-handover:35
--comment Persist exact actor-scoped request identity for explicit next-shift handoff.
CREATE TABLE handover_next_requests (
    original_handover_id UUID NOT NULL REFERENCES handovers(id),
    actor_id BIGINT NOT NULL,
    request_key UUID NOT NULL,
    payload_hash VARCHAR(64) NOT NULL,
    next_link_id UUID NOT NULL REFERENCES handover_next_links(id),
    PRIMARY KEY (original_handover_id, actor_id, request_key)
);
--rollback DROP TABLE handover_next_requests;

--changeset shift-handover:36 dbms:postgresql splitStatements:false
--comment Next-shift request replay is immutable evidence.
CREATE TRIGGER handover_next_requests_immutable BEFORE UPDATE OR DELETE ON handover_next_requests
    FOR EACH ROW EXECUTE FUNCTION handover_reject_evidence_mutation();
--rollback DROP TRIGGER handover_next_requests_immutable ON handover_next_requests;
