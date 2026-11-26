--liquibase formatted sql

--changeset split-med:36
-- Medicine package name captured from MIS (spiMedicineItemKindDetails ->
-- medicinePackageName) at add time. It identifies the package that drives the
-- whole-row blink for blood components ("Компоненти та препарати крові").
-- NULL means "package unknown" (legacy rows, names MIS does not know) - the
-- row simply does not blink; unlike the second-nurse rule this is NOT
-- fail-closed.
ALTER TABLE prescription_items ADD COLUMN IF NOT EXISTS medicine_package_name VARCHAR(255);

--rollback ALTER TABLE prescription_items DROP COLUMN IF EXISTS medicine_package_name;
