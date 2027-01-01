-- After revisions.sql. Multiple immutable ledger rows can now refer to one Supercare sheet.
SET XACT_ABORT ON;
BEGIN TRANSACTION;
DECLARE @obj int = OBJECT_ID(N'llp_import.legacy_sheet', N'U');
IF @obj IS NULL OR COL_LENGTH(N'llp_import.legacy_sheet', N'revision_id') IS NULL
    THROW 52107, 'Run revisions.sql first', 1;
DECLARE @constraintName sysname = (
    SELECT k.name FROM sys.key_constraints k
    WHERE k.parent_object_id=@obj AND k.type='UQ'
      AND INDEX_COL(N'llp_import.legacy_sheet', k.unique_index_id, 1)='target_id'
      AND INDEX_COL(N'llp_import.legacy_sheet', k.unique_index_id, 2) IS NULL
);
IF @constraintName IS NOT NULL
BEGIN
    DECLARE @ddl nvarchar(512)=N'ALTER TABLE llp_import.legacy_sheet DROP CONSTRAINT '+QUOTENAME(@constraintName);
    EXEC(@ddl);
END;
IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE object_id=@obj AND name=N'uq_legacy_target_run')
    CREATE UNIQUE INDEX uq_legacy_target_run ON llp_import.legacy_sheet(target_id,run_id);
COMMIT TRANSACTION;
