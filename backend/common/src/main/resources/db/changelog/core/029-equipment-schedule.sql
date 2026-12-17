--liquibase formatted sql
--changeset supercare:equipment-schedule
CREATE TABLE equipment_check_schedule (
  singleton boolean PRIMARY KEY CHECK(singleton),
  reminder_time time NOT NULL,
  revision integer NOT NULL DEFAULT 0
);
INSERT INTO equipment_check_schedule(singleton,reminder_time) VALUES(true,'09:00');
