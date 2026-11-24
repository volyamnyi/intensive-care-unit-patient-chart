--liquibase formatted sql

--changeset split-med:35
-- Medicine category captured from MIS (spiMedicineItemKindDetails ->
-- medicineCategoryID). The second-nurse confirmation (2P) is mandatory only
-- for category 7 (high risk); every other valid category executes without
-- it. NULL means "category unknown" (legacy rows, names MIS does not know) -
-- the execution rule then fails closed and keeps requiring 2P.
ALTER TABLE prescription_items ADD COLUMN IF NOT EXISTS medicine_category_id BIGINT;

--rollback ALTER TABLE prescription_items DROP COLUMN IF EXISTS medicine_category_id;
