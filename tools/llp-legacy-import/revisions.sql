-- Apply after install.sql, before starting the version-aware importer.
SET XACT_ABORT ON;
BEGIN TRANSACTION;
DECLARE @table int = OBJECT_ID(N'llp_import.legacy_sheet', N'U');
IF @table IS NULL THROW 52105, 'Run install.sql first', 1;
IF COL_LENGTH(N'llp_import.legacy_sheet', N'revision_id') IS NULL
BEGIN
    DECLARE @pk sysname = (SELECT name FROM sys.key_constraints WHERE parent_object_id=@table AND type='PK');
    IF @pk IS NULL THROW 52106, 'Missing legacy sheet primary key', 1;
    ALTER TABLE llp_import.legacy_sheet ADD revision_id bigint IDENTITY(1,1) NOT NULL;
    DECLARE @ddl nvarchar(512) = N'ALTER TABLE llp_import.legacy_sheet DROP CONSTRAINT ' + QUOTENAME(@pk);
    EXEC(@ddl);
    EXEC(N'ALTER TABLE llp_import.legacy_sheet ADD CONSTRAINT pk_legacy_sheet_revision
        PRIMARY KEY (source_id, revision_id)');
END;
COMMIT TRANSACTION;
