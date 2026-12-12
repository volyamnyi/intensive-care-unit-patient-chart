--liquibase formatted sql
--changeset supercare:equipment-returns
ALTER TABLE equipment_inventory_change ADD COLUMN reversal_of uuid UNIQUE REFERENCES equipment_inventory_change(request_id);
CREATE INDEX equipment_inventory_item_history ON equipment_inventory_change(item_id,changed_at DESC,request_id DESC);
