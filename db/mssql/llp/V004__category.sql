-- Preserve the MIS response at prescription time. No retrospective inference.
SET XACT_ABORT ON;
BEGIN TRANSACTION;
IF NOT EXISTS (SELECT 1 FROM llp.schema_history WHERE schema_version=3 AND script_digest='$(MethodDigest)')
    THROW 52040, 'Expected LLP V003', 1;
ALTER TABLE llp.prescription_items ADD medicine_category_name nvarchar(255) NULL;
INSERT llp.schema_history(schema_version, script_digest) VALUES (4, '$(CategoryDigest)');
COMMIT TRANSACTION;
