--liquibase formatted sql

--changeset shift-handover:55
--comment The shift handover source is a prescription list, not an ICU episode; ICU is not part of this module.
ALTER TABLE handover_source_events ADD COLUMN prescription_list_id UUID;
ALTER TABLE handover_source_changes ADD COLUMN prescription_list_id UUID;
CREATE INDEX handover_source_event_list ON handover_source_events (prescription_list_id, received_at, id);
CREATE INDEX handover_source_change_list ON handover_source_changes (prescription_list_id, status);
--rollback DROP INDEX handover_source_change_list;
--rollback DROP INDEX handover_source_event_list;
--rollback ALTER TABLE handover_source_changes DROP COLUMN prescription_list_id;
--rollback ALTER TABLE handover_source_events DROP COLUMN prescription_list_id;