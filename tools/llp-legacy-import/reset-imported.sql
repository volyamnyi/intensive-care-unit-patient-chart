-- DBA only. Stop writers and verify a backup first. Scope: imported Supercare sheets only.
-- Run in the target database. Set both variables after reviewing the dry run.
SET ANSI_DEFAULTS ON;
SET IMPLICIT_TRANSACTIONS OFF;
SET ARITHABORT ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET NUMERIC_ROUNDABORT OFF;
SET QUOTED_IDENTIFIER ON;
SET XACT_ABORT ON;
DECLARE @database sysname = NULL;
DECLARE @expectedSheets bigint = NULL;
IF @@TRANCOUNT <> 0 THROW 52201, 'Use a dedicated session', 1;
IF NOT EXISTS (SELECT 1 FROM llp.schema_history WHERE schema_version=4)
    OR (SELECT MAX(schema_version) FROM llp.schema_history)<>4
    THROW 52202, 'Expected LLP v4', 1;

BEGIN TRY
    BEGIN TRANSACTION;
    DECLARE @targets TABLE(id uniqueidentifier PRIMARY KEY);
    INSERT INTO @targets(id)
    SELECT DISTINCT target_id FROM llp_import.legacy_sheet WITH (TABLOCKX,HOLDLOCK);
    IF EXISTS (SELECT 1 FROM llp_import.legacy_sheet m
        LEFT JOIN llp.prescription_lists p WITH (UPDLOCK,HOLDLOCK)
          ON p.id=m.target_id AND p.patient_id=m.patient_id WHERE p.id IS NULL)
        THROW 52203, 'Ledger and target mismatch', 1;
    DECLARE @sheets bigint = (SELECT COUNT_BIG(*) FROM @targets);
    DECLARE @before bigint = (SELECT COUNT_BIG(*) FROM llp.prescription_lists WITH (TABLOCKX,HOLDLOCK));
    SELECT DB_NAME() AS target_database, @sheets AS imported_sheets, @before-@sheets AS retained_sheets,
        (SELECT COUNT_BIG(*) FROM llp_import.legacy_sheet) AS revisions,
        (SELECT COUNT_BIG(*) FROM llp.vital_sign_lists v JOIN @targets t ON v.prescription_list_id=t.id) AS vitals,
        (SELECT COUNT_BIG(*) FROM llp.prescription_signatures s JOIN llp.prescription_items i ON i.id=s.item_id
            JOIN @targets t ON i.list_id=t.id) AS signatures,
        (SELECT COUNT_BIG(*) FROM llp.prescription_executions e JOIN llp.prescription_day_parts p ON p.id=e.day_part_id
            JOIN llp.prescription_item_days d ON d.id=p.day_id JOIN llp.prescription_items i ON i.id=d.item_id
            JOIN @targets t ON i.list_id=t.id) AS executions;
    IF @database IS NULL OR @expectedSheets IS NULL
    BEGIN
        ROLLBACK TRANSACTION;
        PRINT 'Preview only. No changes.';
        RETURN;
    END;
    IF DB_NAME()<>@database OR @sheets<>@expectedSheets
        THROW 52204, 'Database or imported sheet count changed', 1;

    DELETE e FROM llp.prescription_executions e JOIN llp.prescription_day_parts p ON p.id=e.day_part_id
        JOIN llp.prescription_item_days d ON d.id=p.day_id JOIN llp.prescription_items i ON i.id=d.item_id
        JOIN @targets t ON i.list_id=t.id;
    DELETE s FROM llp.prescription_signatures s JOIN llp.prescription_items i ON i.id=s.item_id
        JOIN @targets t ON i.list_id=t.id;
    DELETE p FROM llp.prescription_day_parts p JOIN llp.prescription_item_days d ON d.id=p.day_id
        JOIN llp.prescription_items i ON i.id=d.item_id JOIN @targets t ON i.list_id=t.id;
    DELETE d FROM llp.prescription_item_days d JOIN llp.prescription_items i ON i.id=d.item_id
        JOIN @targets t ON i.list_id=t.id;
    DELETE i FROM llp.prescription_items i JOIN @targets t ON i.list_id=t.id;
    DELETE e FROM llp.vital_sign_entries e JOIN llp.vital_sign_days d ON d.id=e.day_id
        JOIN llp.vital_sign_lists v ON v.id=d.vital_list_id JOIN @targets t ON v.prescription_list_id=t.id;
    DELETE d FROM llp.vital_sign_days d JOIN llp.vital_sign_lists v ON v.id=d.vital_list_id
        JOIN @targets t ON v.prescription_list_id=t.id;
    DELETE v FROM llp.vital_sign_lists v JOIN @targets t ON v.prescription_list_id=t.id;
    DELETE m FROM llp_import.legacy_sheet m JOIN @targets t ON m.target_id=t.id;
    DELETE p FROM llp.prescription_lists p JOIN @targets t ON p.id=t.id;
    IF EXISTS (SELECT 1 FROM llp_import.legacy_sheet)
        OR (SELECT COUNT_BIG(*) FROM llp.prescription_lists)<>@before-@sheets
        THROW 52205, 'Unexpected remaining sheets', 1;
    COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
