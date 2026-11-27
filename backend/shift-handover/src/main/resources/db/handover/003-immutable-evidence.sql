--liquibase formatted sql

--changeset shift-handover:8 dbms:postgresql splitStatements:false
--comment Block application-level rewriting of confirmation/audit/replay evidence and frozen revisions.
CREATE FUNCTION handover_reject_evidence_mutation() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Handover evidence is append-only' USING ERRCODE = '23514';
END;
$$;
CREATE TRIGGER handover_confirmations_immutable BEFORE UPDATE OR DELETE ON handover_confirmations
    FOR EACH ROW EXECUTE FUNCTION handover_reject_evidence_mutation();
CREATE TRIGGER handover_events_immutable BEFORE UPDATE OR DELETE ON handover_events
    FOR EACH ROW EXECUTE FUNCTION handover_reject_evidence_mutation();
CREATE TRIGGER handover_commands_immutable BEFORE UPDATE OR DELETE ON handover_commands
    FOR EACH ROW EXECUTE FUNCTION handover_reject_evidence_mutation();
CREATE TRIGGER handover_authority_audit_immutable BEFORE UPDATE OR DELETE ON handover_authority_audit
    FOR EACH ROW EXECUTE FUNCTION handover_reject_evidence_mutation();
CREATE FUNCTION handover_protect_frozen_revision() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.frozen_at IS NOT NULL THEN
        RAISE EXCEPTION 'Submitted handover revision is immutable' USING ERRCODE = '23514';
    END IF;
    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER handover_revisions_frozen BEFORE UPDATE OR DELETE ON handover_revisions
    FOR EACH ROW EXECUTE FUNCTION handover_protect_frozen_revision();
--rollback DROP TRIGGER handover_revisions_frozen ON handover_revisions;
--rollback DROP FUNCTION handover_protect_frozen_revision();
--rollback DROP TRIGGER handover_authority_audit_immutable ON handover_authority_audit;
--rollback DROP TRIGGER handover_commands_immutable ON handover_commands;
--rollback DROP TRIGGER handover_events_immutable ON handover_events;
--rollback DROP TRIGGER handover_confirmations_immutable ON handover_confirmations;
--rollback DROP FUNCTION handover_reject_evidence_mutation();
