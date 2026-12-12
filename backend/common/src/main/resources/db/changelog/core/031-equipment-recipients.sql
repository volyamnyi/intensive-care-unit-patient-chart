--liquibase formatted sql
--changeset supercare:equipment-recipients
ALTER TABLE equipment_check_schedule
  ADD COLUMN fault_recipients text NOT NULL DEFAULT '',
  ADD COLUMN missed_recipients text NOT NULL DEFAULT '',
  ADD COLUMN recipients_revision integer NOT NULL DEFAULT 0;
