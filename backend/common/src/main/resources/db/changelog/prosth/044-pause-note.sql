--liquibase formatted sql

--changeset split-prosth:48
ALTER TABLE prosthetics_flow_instances ADD COLUMN pause_note VARCHAR(1000);

--rollback ALTER TABLE prosthetics_flow_instances DROP COLUMN pause_note;
