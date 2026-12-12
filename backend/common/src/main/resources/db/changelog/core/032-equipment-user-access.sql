--liquibase formatted sql
--changeset supercare:equipment-user-access
ALTER TABLE users ADD COLUMN equipment_access text NOT NULL DEFAULT 'NONE'
    CHECK (equipment_access IN ('NONE','WORKER','MANAGER')),
    ADD COLUMN equipment_access_revision integer NOT NULL DEFAULT 0;
CREATE TABLE equipment_access_change (
    user_id bigint NOT NULL REFERENCES users(id),
    revision integer NOT NULL,
    access_level text NOT NULL,
    changed_by bigint NOT NULL REFERENCES users(id),
    changed_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY(user_id,revision)
);
