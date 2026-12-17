--liquibase formatted sql
--changeset supercare:equipment-inventory
CREATE SEQUENCE equipment_item_id_seq OWNED BY equipment_item.id;
SELECT setval('equipment_item_id_seq', COALESCE(MAX(id),0)+1, false) FROM equipment_item;
ALTER TABLE equipment_item ALTER COLUMN id SET DEFAULT nextval('equipment_item_id_seq');
CREATE TABLE equipment_inventory_change (
    request_id uuid PRIMARY KEY,
    item_id integer NOT NULL REFERENCES equipment_item,
    name text NOT NULL,
    from_room integer REFERENCES equipment_room,
    to_room integer NOT NULL REFERENCES equipment_room,
    actor_id bigint NOT NULL REFERENCES users,
    changed_at timestamptz NOT NULL DEFAULT now(),
    reason text NOT NULL,
    CHECK (from_room IS DISTINCT FROM to_room)
);
INSERT INTO permissions (code,label,description,category) VALUES
('EQUIPMENT_MANAGE','Обладнання кабінетів','Додавання та переміщення обладнання','Обладнання');
