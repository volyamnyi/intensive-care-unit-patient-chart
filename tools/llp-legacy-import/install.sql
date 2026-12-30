-- Run once in the shared database. Do not grant application users access to the archive.
SET XACT_ABORT ON;
BEGIN TRANSACTION;
IF (SELECT MAX(schema_version) FROM llp.schema_history) <> 4
    OR NOT EXISTS (SELECT 1 FROM llp.schema_history WHERE schema_version = 4)
    THROW 52100, 'Expected LLP v4', 1;
IF SCHEMA_ID(N'llp_import') IS NULL EXEC(N'CREATE SCHEMA llp_import AUTHORIZATION dbo');
CREATE TABLE llp_import.legacy_sheet (
    source_id int NOT NULL PRIMARY KEY,
    patient_id bigint NOT NULL,
    target_id uniqueidentifier NOT NULL UNIQUE REFERENCES llp.prescription_lists(id),
    source_digest char(64) NOT NULL,
    source_json nvarchar(max) NOT NULL CHECK (ISJSON(source_json)=1),
    imported_at datetime2(6) NOT NULL DEFAULT SYSUTCDATETIME(),
    imported_by nvarchar(128) NOT NULL DEFAULT ORIGINAL_LOGIN(),
    run_id uniqueidentifier NOT NULL
);
COMMIT TRANSACTION;
