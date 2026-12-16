-- DBA only. Generate DoctorEleks.sql with build-doctoreleks.cjs.
-- Select DoctorEleks in SSMS. Run the ENTIRE batch. Default: rollback rehearsal.
DECLARE @Apply bit = 0;
IF DB_NAME() COLLATE Latin1_General_100_BIN2 <> N'DoctorEleks'
    THROW 53000, 'Select DoctorEleks in SSMS', 1;
IF @@TRANCOUNT <> 0 OR (@@OPTIONS & 2) <> 0
    THROW 53001, 'Use a new session with implicit transactions OFF', 1;
IF ISNULL(IS_MEMBER('db_owner'), 0) <> 1
    THROW 53002, 'DBA session required', 1;
SET NOCOUNT ON;
SET XACT_ABORT ON;
SET LOCK_TIMEOUT 5000;
DECLARE @lock int;
BEGIN TRY
    BEGIN TRANSACTION;
    EXEC @lock = sys.sp_getapplock @Resource=N'Supercare.LLP.Install',
        @LockMode='Exclusive', @LockOwner='Transaction', @LockTimeout=0;
    IF @lock < 0 THROW 53003, 'Another installation is running', 1;
    IF SCHEMA_ID('llp') IS NOT NULL OR SCHEMA_ID('llp_transfer') IS NOT NULL
        THROW 53004, 'Existing LLP schema: stop and check schema_history', 1;
    IF NOT EXISTS (SELECT 1 FROM sys.databases WHERE database_id=DB_ID()
        AND is_read_only=0 AND is_read_committed_snapshot_on=0
        AND compatibility_level >= 160
        AND (CONVERT(int,COLLATIONPROPERTY(collation_name,'ComparisonStyle')) & 3)=1)
        THROW 53005, 'Review compatibility, CI/AS, RCSI or read-only state with DBA; do not change MIS settings', 1;
    -- @baseline
    IF NOT EXISTS (SELECT 1 FROM llp.schema_history
        WHERE schema_version=1 AND script_digest='$(ScriptDigest)')
        THROW 53007, 'Baseline mismatch', 1;
    -- @transfer
    -- @verify

    SELECT SCHEMA_NAME(schema_id) AS schema_name, COUNT(*) AS table_count FROM sys.tables
        WHERE schema_id IN (SCHEMA_ID('llp'),SCHEMA_ID('llp_transfer')) GROUP BY schema_id;
    IF @Apply=1
    BEGIN
        COMMIT TRANSACTION;
        PRINT 'LLP COMMITTED';
    END
    ELSE
    BEGIN
        ROLLBACK TRANSACTION;
        PRINT 'LLP REHEARSAL ROLLED BACK';
    END;
END TRY
BEGIN CATCH
    IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
