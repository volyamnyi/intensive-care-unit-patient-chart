--liquibase formatted sql

--changeset split-prosth:47
ALTER TABLE prosthetics_orders ADD COLUMN mis_order_number TEXT;

--rollback ALTER TABLE prosthetics_orders DROP COLUMN mis_order_number;
