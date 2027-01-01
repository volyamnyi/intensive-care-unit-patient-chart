-- One-time reset BEFORE clinical use. Stop writers and verify a backup first.
-- Run in the target database. Set both variables after reviewing the dry run.
SET ANSI_DEFAULTS ON;
SET IMPLICIT_TRANSACTIONS OFF;
SET ARITHABORT ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET NUMERIC_ROUNDABORT OFF;
SET QUOTED_IDENTIFIER ON;
SET NOCOUNT ON;
SET XACT_ABORT ON;
DECLARE @database sysname = NULL;
DECLARE @expectedSheets bigint = NULL;
IF @@TRANCOUNT <> 0 THROW 52201, 'Use a dedicated session', 1;
IF NOT EXISTS (SELECT 1 FROM llp.schema_history WHERE schema_version=4)
    OR (SELECT MAX(schema_version) FROM llp.schema_history)<>4
    THROW 52202, 'Expected LLP v4', 1;

IF DB_NAME()<>N'LLPLab' OR NOT EXISTS (SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'LLPLab' AND value=N'synthetic-v1') OR (SELECT MAX(schema_version) FROM llp.schema_history)<>4 THROW 52200,'Wrong lab',1;
BEGIN TRANSACTION;
DECLARE @sheets bigint = (SELECT COUNT_BIG(*) FROM llp.prescription_lists WITH (TABLOCKX, HOLDLOCK));
SELECT DB_NAME() AS target_database, @sheets AS sheets,
    (SELECT COUNT_BIG(*) FROM llp.vital_sign_lists) AS vitals,
    (SELECT COUNT_BIG(*) FROM llp.prescription_executions) AS executions,
    (SELECT COUNT_BIG(*) FROM llp.prescription_signatures) AS signatures,
    (SELECT COUNT_BIG(*) FROM llp_import.legacy_sheet) AS revisions;
IF @database IS NULL OR @expectedSheets IS NULL
BEGIN
    ROLLBACK TRANSACTION;
    PRINT 'Preview only. No changes.';
    RETURN;
END;
IF DB_NAME()<>@database OR @sheets<>@expectedSheets
    THROW 52203, 'Database or sheet count changed', 1;

DELETE FROM llp_import.legacy_sheet;
DELETE FROM llp.prescription_signatures;
DELETE FROM llp.prescription_executions;
DELETE FROM llp.prescription_day_parts;
DELETE FROM llp.prescription_item_days;
DELETE FROM llp.prescription_items;
DELETE FROM llp.vital_sign_entries;
DELETE FROM llp.vital_sign_days;
DELETE FROM llp.vital_sign_lists;
DELETE FROM llp.prescription_lists;
IF EXISTS (SELECT 1 FROM llp.prescription_lists) OR EXISTS (SELECT 1 FROM llp.vital_sign_lists)
    OR EXISTS (SELECT 1 FROM llp_import.legacy_sheet)
    THROW 52204, 'Reset verification failed', 1;
COMMIT TRANSACTION;
