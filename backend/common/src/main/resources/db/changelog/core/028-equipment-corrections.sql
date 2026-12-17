--liquibase formatted sql
--changeset supercare:equipment-corrections
ALTER TABLE equipment_check ADD COLUMN corrected_items jsonb, ADD COLUMN revision integer NOT NULL DEFAULT 0;
CREATE TABLE equipment_check_correction (
    check_id uuid NOT NULL REFERENCES equipment_check,
    revision integer NOT NULL,
    request_id uuid NOT NULL,
    item_id integer NOT NULL,
    previous_item jsonb NOT NULL,
    corrected_item jsonb NOT NULL,
    reason text NOT NULL,
    actor_id bigint NOT NULL REFERENCES users,
    actor_name text NOT NULL,
    changed_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY(check_id, revision),
    UNIQUE(check_id, request_id)
);
INSERT INTO permissions(code,label,description,category) VALUES
('EQUIPMENT_CORRECT','Виправлення перевірок','Виправлення записів у журналі перевірок','Обладнання');
