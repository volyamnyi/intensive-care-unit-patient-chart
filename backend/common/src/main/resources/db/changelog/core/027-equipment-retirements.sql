--liquibase formatted sql
--changeset supercare:equipment-retirements
ALTER TABLE equipment_item ADD COLUMN active boolean NOT NULL DEFAULT true;
CREATE TABLE equipment_retirement (
    item_id integer PRIMARY KEY REFERENCES equipment_item,
    replacement_id integer UNIQUE REFERENCES equipment_item,
    room_id integer NOT NULL REFERENCES equipment_room,
    actor_id bigint NOT NULL REFERENCES users,
    reason text NOT NULL,
    request_id uuid NOT NULL UNIQUE,
    changed_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    CHECK (item_id IS DISTINCT FROM replacement_id)
);
