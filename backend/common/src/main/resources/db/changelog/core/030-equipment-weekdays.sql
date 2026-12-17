--liquibase formatted sql
--changeset supercare:equipment-weekdays
ALTER TABLE equipment_check_schedule ADD COLUMN check_day integer NOT NULL DEFAULT 1 CHECK(check_day BETWEEN 1 AND 7),
 ADD COLUMN reminder_day integer NOT NULL DEFAULT 2 CHECK(reminder_day BETWEEN 1 AND 7);
CREATE TABLE equipment_check_day_history (
 effective_date date PRIMARY KEY, check_day integer NOT NULL CHECK(check_day BETWEEN 1 AND 7)
);
