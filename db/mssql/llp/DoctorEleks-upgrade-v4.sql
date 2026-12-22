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
    IF (SELECT MAX(schema_version) FROM llp.schema_history) <> 3
        THROW 53009, 'Upgrade requires LLP V003', 1;
    EXEC sys.sp_executesql N'-- Preserve the MIS response at prescription time. No retrospective inference.
SET XACT_ABORT ON;
BEGIN TRANSACTION;
IF NOT EXISTS (SELECT 1 FROM llp.schema_history WHERE schema_version=3 AND script_digest=''b69ad15c1385d5844105c1199695e63cff996ff69a80754fc6b8228be37cb1e8'')
    THROW 52040, ''Expected LLP V003'', 1;
ALTER TABLE llp.prescription_items ADD medicine_category_name nvarchar(255) NULL;
INSERT llp.schema_history(schema_version, script_digest) VALUES (4, ''22c3aa5ef092cf85fe320432ca6cc7525a7c1fae8f78ecb25e5d1f10055b3e2e'');
COMMIT TRANSACTION;
';
    EXEC sys.sp_executesql N'IF NOT EXISTS (SELECT 1 FROM llp.schema_history WHERE schema_version=4 AND script_digest=''22c3aa5ef092cf85fe320432ca6cc7525a7c1fae8f78ecb25e5d1f10055b3e2e'')
    OR NOT EXISTS (SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID(''llp.prescription_items'')
        AND name=''medicine_category_name'' AND TYPE_NAME(user_type_id)=''nvarchar'' AND max_length=510
        AND is_nullable=1 AND is_computed=0 AND default_object_id=0)
    THROW 52042, ''Unexpected V004 medicine category snapshot'', 1;

-- The report reads the stored plan and actual administrations. Check the
-- contract on both installation profiles, including databases upgraded from v3.
IF (SELECT COUNT(*) FROM llp.schema_history) <> 4
    THROW 52043, ''Expected exactly LLP schema versions 1 through 4'', 1;
IF EXISTS (
    SELECT 1
    FROM (VALUES
        (''prescription_lists'',      ''patient_id'',          ''bigint'',           8),
        (''prescription_lists'',      ''hospitalization_id'',  ''uniqueidentifier'',16),
        (''prescription_items'',      ''medicine_name'',       ''nvarchar'',      1000),
        (''prescription_items'',      ''medicine_method'',     ''nvarchar'',       510),
        (''prescription_items'',      ''medicine_category_id'',''bigint'',           8),
        (''prescription_items'',      ''regime'',              ''nvarchar'',       510),
        (''prescription_item_days'',  ''day_date'',            ''date'',             3),
        (''prescription_day_parts'',  ''period'',              ''nvarchar'',        16),
        (''prescription_day_parts'',  ''dose'',                ''nvarchar'',       200),
        (''prescription_day_parts'',  ''is_planned'',          ''bit'',              1),
        (''prescription_day_parts'',  ''is_planned_finished'', ''bit'',              1),
        (''prescription_day_parts'',  ''is_completed'',        ''bit'',              1),
        (''prescription_day_parts'',  ''is_completed_finished'',''bit'',             1),
        (''prescription_executions'', ''status'',              ''nvarchar'',        64),
        (''prescription_executions'', ''actual_dose'',         ''nvarchar'',       200),
        (''prescription_executions'', ''administered_at'',     ''datetime2'',        8)
    ) AS expected(table_name, column_name, type_name, bytes)
    WHERE NOT EXISTS (
        SELECT 1 FROM sys.columns c
        WHERE c.object_id=OBJECT_ID(N''llp.'' + expected.table_name, N''U'')
          AND c.name=expected.column_name AND TYPE_NAME(c.user_type_id)=expected.type_name
          AND c.max_length=expected.bytes AND c.is_computed=0
          AND (expected.type_name <> ''datetime2'' OR c.scale=6)
    )
) THROW 52044, ''Unexpected LLP prescription or administration columns for antibiotic reporting'', 1;
';
    EXEC sys.sp_executesql N'SET NOCOUNT ON;
IF NOT EXISTS (SELECT 1 FROM llp.schema_history WHERE schema_version=3 AND script_digest=''b69ad15c1385d5844105c1199695e63cff996ff69a80754fc6b8228be37cb1e8'')
    OR NOT EXISTS (SELECT 1 FROM sys.triggers WHERE object_id=OBJECT_ID(N''llp.require_medicine_method'')
        AND parent_id=OBJECT_ID(N''llp.prescription_items'') AND is_disabled=0)
    THROW 52032, ''Missing V003 administration route validation'', 1;
IF NOT EXISTS (SELECT 1 FROM llp.schema_history WHERE schema_version=1 AND script_digest=''c6e01a655f760178c32d176659ae22b09a20a8cebbb9d14767b919f75efeaf3d'')
    THROW 51001, ''Unexpected baseline digest'', 1;
IF NOT EXISTS (SELECT 1 FROM llp.schema_history WHERE schema_version=2 AND script_digest=''20be24c1fa1822c70f4c77e3f3cce806d64cd05701d5e1d5338c1f25f3a4f04e'')
    THROW 51008, ''Unexpected transfer digest'', 1;
IF (SELECT COUNT(*) FROM sys.tables WHERE schema_id=SCHEMA_ID(''llp_transfer'')) <> 3
    THROW 51009, ''Unexpected transfer table count'', 1;
IF (SELECT COUNT(*) FROM sys.foreign_keys WHERE schema_id=SCHEMA_ID(''llp_transfer'')
    AND is_disabled=0 AND is_not_trusted=0) <> 2
    THROW 51010, ''Unexpected transfer FK count'', 1;
IF (SELECT COUNT(*) FROM sys.check_constraints WHERE schema_id=SCHEMA_ID(''llp_transfer'')
    AND is_disabled=0 AND is_not_trusted=0) <> 4
    THROW 51011, ''Unexpected transfer check count'', 1;
IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID(''llp_transfer.transfer_checkpoint'')
    AND name=''pk_transfer_checkpoint'')
    THROW 51012, ''Missing transfer checkpoint key'', 1;
IF (SELECT COUNT(*) FROM sys.tables WHERE schema_id=SCHEMA_ID(''llp'')) <> 14
    THROW 51002, ''Unexpected table count'', 1;
IF (SELECT COUNT(*) FROM sys.foreign_keys WHERE schema_id=SCHEMA_ID(''llp'')
    AND is_disabled=0 AND is_not_trusted=0) <> 8
    THROW 51003, ''Unexpected FK count'', 1;
IF (SELECT COUNT(*) FROM sys.check_constraints WHERE schema_id=SCHEMA_ID(''llp'')
    AND is_disabled=0 AND is_not_trusted=0) <> 4
    THROW 51004, ''Unexpected check count'', 1;
IF (SELECT COUNT(*) FROM sys.indexes i JOIN sys.tables t ON t.object_id=i.object_id
    WHERE t.schema_id=SCHEMA_ID(''llp'') AND i.index_id>0 AND i.is_disabled=0) <> 29
    THROW 51005, ''Unexpected index count'', 1;
IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID(''llp.prescription_item_days'')
    AND name=''uq_prescription_item_days_item_date'' AND has_filter=1 AND is_unique=1)
    THROW 51006, ''Missing active day uniqueness'', 1;

IF NOT EXISTS (SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID(''llp.catalog_metadata'')
    AND name=''setting_key'' AND collation_name=''Latin1_General_100_BIN2'')
    THROW 51013, ''Unexpected catalog key collation'', 1;

-- The image-specific catalog signature is only applicable to the marked Docker lab.
IF EXISTS (SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=''LLPLab'' AND value=N''synthetic-v1'')
BEGIN
DECLARE @catalog nvarchar(max);
WITH structure AS (
    SELECT CONCAT(''column|'',t.name,''|'',c.column_id,''|'',c.name,''|'',TYPE_NAME(c.user_type_id),''|'',
                  c.max_length,''|'',c.precision,''|'',c.scale,''|'',c.is_nullable,''|'',c.is_identity,''|'',
                  c.is_computed,''|'',c.collation_name,''|'',d.definition) AS entry
    FROM sys.tables t JOIN sys.columns c ON t.object_id=c.object_id
    LEFT JOIN sys.default_constraints d ON d.object_id=c.default_object_id
    WHERE t.schema_id=SCHEMA_ID(''llp'')
      AND NOT (t.name=''prescription_items'' AND c.name=''medicine_category_name'') -- checked by verify-category.sql
    UNION ALL
    SELECT CONCAT(''key|'',t.name,''|'',IIF(i.is_primary_key=1,''PK'',i.name),''|'',i.is_unique,''|'',i.type_desc,''|'',
                  i.filter_definition,''|'',k.key_ordinal,''|'',c.name,''|'',k.is_descending_key,''|'',k.is_included_column)
    FROM sys.tables t JOIN sys.indexes i ON t.object_id=i.object_id
    JOIN sys.index_columns k ON i.object_id=k.object_id AND i.index_id=k.index_id
    JOIN sys.columns c ON c.object_id=k.object_id AND c.column_id=k.column_id
    WHERE t.schema_id=SCHEMA_ID(''llp'')
    UNION ALL
    SELECT CONCAT(''fk|'',OBJECT_NAME(f.parent_object_id),''|'',COL_NAME(f.parent_object_id,k.parent_column_id),
                  ''|'',OBJECT_SCHEMA_NAME(f.referenced_object_id),''|'',OBJECT_NAME(f.referenced_object_id),''|'',
                  COL_NAME(f.referenced_object_id,k.referenced_column_id),''|'',f.delete_referential_action,''|'',
                  f.update_referential_action)
    FROM sys.foreign_keys f JOIN sys.foreign_key_columns k ON f.object_id=k.constraint_object_id
    WHERE f.schema_id=SCHEMA_ID(''llp'')
    UNION ALL
    SELECT CONCAT(''check|'',OBJECT_NAME(parent_object_id),''|'',definition)
    FROM sys.check_constraints WHERE schema_id=SCHEMA_ID(''llp'')
)
SELECT @catalog=STRING_AGG(CONVERT(nvarchar(max),entry) COLLATE Latin1_General_100_BIN2,NCHAR(10))
    WITHIN GROUP (ORDER BY entry COLLATE Latin1_General_100_BIN2) FROM structure;
DECLARE @signature char(64)=CONVERT(char(64),HASHBYTES(''SHA2_256'',@catalog),2);
IF @signature IS NULL OR @signature <> ''13D0CC5F8713333203E46A7236DA7E2648F90BB09FAC85CFB1198C974713BFE3''
    THROW 51007, ''LLP catalog drift: compare columns, defaults, keys, collation and checks'', 1;
END;
PRINT ''LLP baseline verified'';
';
    SELECT schema_version, script_digest FROM llp.schema_history ORDER BY schema_version;
    PRINT 'LLP V004 verified: administration routes and antibiotic reporting';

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
