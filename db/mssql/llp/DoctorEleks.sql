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
    EXEC sys.sp_executesql N'-- SQL Server 2022. DBA package, never executed by Spring.
-- Requires an empty namespace. Replays are checked by the deployment tool.
SET XACT_ABORT ON;
SET ANSI_NULLS ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET ARITHABORT ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET QUOTED_IDENTIFIER ON;
SET NUMERIC_ROUNDABORT OFF;
BEGIN TRANSACTION;
IF SCHEMA_ID(N''llp'') IS NOT NULL THROW 51000, ''Existing llp schema'', 1;
EXEC(N''CREATE SCHEMA llp AUTHORIZATION dbo'');

CREATE TABLE llp.prescription_lists (
    id uniqueidentifier NOT NULL,
    patient_id bigint NOT NULL,
    hospitalization_id uniqueidentifier NULL,
    department_id bigint NULL,
    document_name nvarchar(255) NULL,
    status nvarchar(32) COLLATE Latin1_General_100_BIN2 NOT NULL DEFAULT ''Saved'',
    editing_user_id uniqueidentifier NULL,
    editing_started_at datetime2(6) NULL,
    created_at datetime2(6) NOT NULL DEFAULT SYSDATETIME(),
    created_by bigint NOT NULL DEFAULT 0,
    updated_at datetime2(6) NOT NULL DEFAULT SYSDATETIME(),
    updated_by bigint NOT NULL DEFAULT 0,
    version int NOT NULL DEFAULT 0,
    is_deleted bit NULL DEFAULT 0,
    CONSTRAINT pk_prescription_lists PRIMARY KEY (id)
);

CREATE TABLE llp.prescription_items (
    id uniqueidentifier NOT NULL,
    list_id uniqueidentifier NOT NULL,
    medicine_name nvarchar(500) NOT NULL,
    medicine_method nvarchar(255) NULL,
    regime nvarchar(255) NULL,
    status nvarchar(32) COLLATE Latin1_General_100_BIN2 NULL,
    sort_order int NULL DEFAULT 0,
    created_at datetime2(6) NOT NULL DEFAULT SYSDATETIME(),
    created_by bigint NOT NULL DEFAULT 0,
    updated_at datetime2(6) NOT NULL DEFAULT SYSDATETIME(),
    updated_by bigint NOT NULL DEFAULT 0,
    version int NOT NULL DEFAULT 0,
    is_deleted bit NULL DEFAULT 0,
    medicine_atc_code nvarchar(20) NULL,
    medicine_category_id bigint NULL,
    medicine_package_name nvarchar(255) NULL,
    CONSTRAINT pk_prescription_items PRIMARY KEY (id),
    CONSTRAINT fk_prescription_items FOREIGN KEY (list_id) REFERENCES llp.prescription_lists(id)
);

CREATE TABLE llp.prescription_item_days (
    id uniqueidentifier NOT NULL,
    item_id uniqueidentifier NOT NULL,
    day_date date NOT NULL,
    created_at datetime2(6) NOT NULL DEFAULT SYSDATETIME(),
    created_by bigint NOT NULL DEFAULT 0,
    updated_at datetime2(6) NOT NULL DEFAULT SYSDATETIME(),
    updated_by bigint NOT NULL DEFAULT 0,
    version int NOT NULL DEFAULT 0,
    is_deleted bit NULL DEFAULT 0,
    CONSTRAINT pk_prescription_item_days PRIMARY KEY (id),
    CONSTRAINT fk_prescription_item_days FOREIGN KEY (item_id) REFERENCES llp.prescription_items(id)
);

CREATE TABLE llp.prescription_day_parts (
    id uniqueidentifier NOT NULL,
    day_id uniqueidentifier NOT NULL,
    period nvarchar(8) COLLATE Latin1_General_100_BIN2 NOT NULL,
    dose nvarchar(100) NULL,
    is_planned bit NULL DEFAULT 0,
    is_planned_finished bit NULL DEFAULT 0,
    is_completed bit NULL DEFAULT 0,
    is_completed_finished bit NULL DEFAULT 0,
    doctor_name nvarchar(255) NULL,
    nurse_name nvarchar(255) NULL,
    created_at datetime2(6) NOT NULL DEFAULT SYSDATETIME(),
    created_by bigint NOT NULL DEFAULT 0,
    updated_at datetime2(6) NOT NULL DEFAULT SYSDATETIME(),
    updated_by bigint NOT NULL DEFAULT 0,
    version int NOT NULL DEFAULT 0,
    is_deleted bit NULL DEFAULT 0,
    CONSTRAINT pk_prescription_day_parts PRIMARY KEY (id),
    CONSTRAINT fk_prescription_day_parts FOREIGN KEY (day_id) REFERENCES llp.prescription_item_days(id),
    CONSTRAINT ck_prescription_day_parts CHECK (period IN (''morning'',''day'',''evening'',''night''))
);

CREATE TABLE llp.prescription_executions (
    id uniqueidentifier NOT NULL,
    day_part_id uniqueidentifier NOT NULL,
    executed_by uniqueidentifier NULL,
    executed_at datetime2(6) NULL,
    actual_dose nvarchar(100) NULL,
    status nvarchar(32) COLLATE Latin1_General_100_BIN2 NULL,
    requires_2p_auth bit NULL DEFAULT 0,
    second_person_id uniqueidentifier NULL,
    comment nvarchar(max) NULL,
    created_at datetime2(6) NOT NULL DEFAULT SYSDATETIME(),
    created_by bigint NOT NULL DEFAULT 0,
    updated_at datetime2(6) NOT NULL DEFAULT SYSDATETIME(),
    updated_by bigint NOT NULL DEFAULT 0,
    version int NOT NULL DEFAULT 0,
    is_deleted bit NULL DEFAULT 0,
    administered_at datetime2(6) NULL,
    dispensed_at datetime2(6) NULL,
    administered_at_manual bit NOT NULL DEFAULT 0,
    CONSTRAINT pk_prescription_executions PRIMARY KEY (id),
    CONSTRAINT fk_prescription_executions FOREIGN KEY (day_part_id) REFERENCES llp.prescription_day_parts(id)
);

CREATE TABLE llp.prescription_signatures (
    id uniqueidentifier NOT NULL,
    item_id uniqueidentifier NULL,
    user_id uniqueidentifier NOT NULL,
    role nvarchar(32) NOT NULL,
    signed_at datetime2(6) NOT NULL DEFAULT SYSDATETIME(),
    hash nvarchar(255) NULL,
    status nvarchar(32) COLLATE Latin1_General_100_BIN2 NULL,
    created_at datetime2(6) NOT NULL DEFAULT SYSDATETIME(),
    created_by bigint NOT NULL DEFAULT 0,
    updated_at datetime2(6) NOT NULL DEFAULT SYSDATETIME(),
    updated_by bigint NOT NULL DEFAULT 0,
    version int NOT NULL DEFAULT 0,
    is_deleted bit NULL DEFAULT 0,
    CONSTRAINT pk_prescription_signatures PRIMARY KEY (id),
    CONSTRAINT fk_prescription_signatures FOREIGN KEY (item_id) REFERENCES llp.prescription_items(id)
);

CREATE TABLE llp.vital_sign_lists (
    id uniqueidentifier NOT NULL,
    prescription_list_id uniqueidentifier NOT NULL,
    created_at datetime2(6) NOT NULL DEFAULT SYSDATETIME(),
    created_by bigint NOT NULL DEFAULT 0,
    updated_at datetime2(6) NOT NULL DEFAULT SYSDATETIME(),
    updated_by bigint NOT NULL DEFAULT 0,
    version int NOT NULL DEFAULT 0,
    is_deleted bit NULL DEFAULT 0,
    CONSTRAINT pk_vital_sign_lists PRIMARY KEY (id),
    CONSTRAINT fk_vital_sign_lists FOREIGN KEY (prescription_list_id) REFERENCES llp.prescription_lists(id)
);

CREATE TABLE llp.vital_sign_days (
    id uniqueidentifier NOT NULL,
    vital_list_id uniqueidentifier NOT NULL,
    day_date date NOT NULL,
    created_at datetime2(6) NOT NULL DEFAULT SYSDATETIME(),
    created_by bigint NOT NULL DEFAULT 0,
    updated_at datetime2(6) NOT NULL DEFAULT SYSDATETIME(),
    updated_by bigint NOT NULL DEFAULT 0,
    version int NOT NULL DEFAULT 0,
    is_deleted bit NULL DEFAULT 0,
    CONSTRAINT pk_vital_sign_days PRIMARY KEY (id),
    CONSTRAINT fk_vital_sign_days FOREIGN KEY (vital_list_id) REFERENCES llp.vital_sign_lists(id)
);

CREATE TABLE llp.vital_sign_entries (
    id uniqueidentifier NOT NULL,
    day_id uniqueidentifier NOT NULL,
    period nvarchar(8) COLLATE Latin1_General_100_BIN2 NOT NULL,
    temperature decimal(4,1) NULL,
    systolic_bp int NULL,
    diastolic_bp int NULL,
    spo2 int NULL,
    pulse int NULL,
    stool nvarchar(50) NULL,
    pain_score int NULL,
    created_at datetime2(6) NOT NULL DEFAULT SYSDATETIME(),
    created_by bigint NOT NULL DEFAULT 0,
    updated_at datetime2(6) NOT NULL DEFAULT SYSDATETIME(),
    updated_by bigint NOT NULL DEFAULT 0,
    version int NOT NULL DEFAULT 0,
    is_deleted bit NULL DEFAULT 0,
    CONSTRAINT pk_vital_sign_entries PRIMARY KEY (id),
    CONSTRAINT fk_vital_sign_entries FOREIGN KEY (day_id) REFERENCES llp.vital_sign_days(id),
    CONSTRAINT ck_vital_sign_entries CHECK (period IN (''morning'',''day'',''evening'',''night'') AND pain_score BETWEEN 0 AND 10)
);

CREATE TABLE llp.drug_interaction_drugs (
    id uniqueidentifier NOT NULL,
    atc_code nvarchar(20) COLLATE Latin1_General_100_BIN2 NOT NULL,
    source_id nvarchar(50) NULL,
    generic_en nvarchar(500) NULL,
    ukrainian_raw nvarchar(500) NOT NULL,
    confidence decimal(5,3) NULL,
    created_at datetime2(6) NOT NULL DEFAULT SYSDATETIME(),
    created_by bigint NOT NULL DEFAULT 0,
    updated_at datetime2(6) NOT NULL DEFAULT SYSDATETIME(),
    updated_by bigint NOT NULL DEFAULT 0,
    version int NOT NULL DEFAULT 0,
    is_deleted bit NULL DEFAULT 0,
    CONSTRAINT pk_drug_interaction_drugs PRIMARY KEY (id)
);

CREATE TABLE llp.drug_interaction_pairs (
    id uniqueidentifier NOT NULL,
    drug_a_atc nvarchar(20) COLLATE Latin1_General_100_BIN2 NOT NULL,
    drug_b_atc nvarchar(20) COLLATE Latin1_General_100_BIN2 NOT NULL,
    severity nvarchar(16) COLLATE Latin1_General_100_BIN2 NOT NULL,
    interaction nvarchar(max) NOT NULL,
    interaction_id nvarchar(100) NULL,
    interaction_confidence decimal(5,3) NULL,
    row_hash char(64) COLLATE Latin1_General_100_BIN2 NOT NULL,
    created_at datetime2(6) NOT NULL DEFAULT SYSDATETIME(),
    created_by bigint NOT NULL DEFAULT 0,
    updated_at datetime2(6) NOT NULL DEFAULT SYSDATETIME(),
    updated_by bigint NOT NULL DEFAULT 0,
    version int NOT NULL DEFAULT 0,
    is_deleted bit NULL DEFAULT 0,
    CONSTRAINT pk_drug_interaction_pairs PRIMARY KEY (id),
    CONSTRAINT ck_drug_interaction_pairs CHECK (drug_a_atc < drug_b_atc)
);

CREATE TABLE llp.audit_outbox (
    audit_id uniqueidentifier NOT NULL,
    payload nvarchar(max) NOT NULL,
    payload_hash char(64) COLLATE Latin1_General_100_BIN2 NOT NULL,
    created_at datetimeoffset(6) NOT NULL DEFAULT TODATETIMEOFFSET(SYSUTCDATETIME(), ''+00:00''),
    relay_status nvarchar(16) COLLATE Latin1_General_100_BIN2 NOT NULL DEFAULT ''PENDING'',
    relay_attempts int NOT NULL DEFAULT 0,
    next_attempt_at datetimeoffset(6) NOT NULL DEFAULT TODATETIMEOFFSET(SYSUTCDATETIME(), ''+00:00''),
    lease_until datetimeoffset(6) NULL,
    delivered_at datetimeoffset(6) NULL,
    last_error_code nvarchar(100) NULL,
    CONSTRAINT pk_audit_outbox PRIMARY KEY (audit_id),
    CONSTRAINT ck_audit_outbox CHECK (ISJSON(payload) = 1 AND relay_attempts >= 0 AND relay_status IN (''PENDING'',''PROCESSING'',''DELIVERED'',''DEAD''))
);

CREATE INDEX idx_prescription_lists_patient ON llp.prescription_lists (patient_id);
CREATE INDEX idx_prescription_lists_status ON llp.prescription_lists (status);
CREATE INDEX idx_prescription_items_list ON llp.prescription_items (list_id);
CREATE INDEX idx_prescription_item_days_item ON llp.prescription_item_days (item_id);
CREATE INDEX idx_prescription_day_parts_day ON llp.prescription_day_parts (day_id);
CREATE INDEX idx_prescription_executions_day_part ON llp.prescription_executions (day_part_id);
CREATE INDEX idx_vital_sign_days_list ON llp.vital_sign_days (vital_list_id);
CREATE UNIQUE INDEX uq_drug_interaction_drugs_atc ON llp.drug_interaction_drugs (atc_code);
CREATE UNIQUE INDEX uq_drug_interaction_pairs ON llp.drug_interaction_pairs (drug_a_atc, drug_b_atc, severity, row_hash);
CREATE INDEX idx_drug_interaction_pairs_a ON llp.drug_interaction_pairs (drug_a_atc, severity);
CREATE INDEX idx_drug_interaction_pairs_b ON llp.drug_interaction_pairs (drug_b_atc, severity);
CREATE INDEX idx_med_audit_outbox_poll ON llp.audit_outbox (relay_status, next_attempt_at, created_at);
CREATE UNIQUE INDEX uq_vital_sign_lists_prescription ON llp.vital_sign_lists (prescription_list_id);
CREATE UNIQUE INDEX uq_prescription_item_days_item_date ON llp.prescription_item_days (item_id, day_date) WHERE (is_deleted = 0);
CREATE UNIQUE INDEX uq_vital_entries_day_period ON llp.vital_sign_entries (day_id, period);

CREATE TABLE llp.catalog_metadata (
    setting_key nvarchar(100) COLLATE Latin1_General_100_BIN2 NOT NULL PRIMARY KEY,
    setting_value nvarchar(max) NOT NULL
);

CREATE TABLE llp.schema_history (
    schema_version int NOT NULL PRIMARY KEY,
    script_digest char(64) NOT NULL,
    applied_at datetimeoffset(6) NOT NULL DEFAULT TODATETIMEOFFSET(SYSUTCDATETIME(), ''+00:00'')
);
INSERT llp.schema_history(schema_version, script_digest) VALUES (1, ''c6e01a655f760178c32d176659ae22b09a20a8cebbb9d14767b919f75efeaf3d'');
COMMIT TRANSACTION;
';
    IF NOT EXISTS (SELECT 1 FROM llp.schema_history
        WHERE schema_version=1 AND script_digest='c6e01a655f760178c32d176659ae22b09a20a8cebbb9d14767b919f75efeaf3d')
        THROW 53007, 'Baseline mismatch', 1;
    EXEC sys.sp_executesql N'-- SQL Server 2022. DBA package, never executed by Spring.
-- Protected transfer journal. Runtime keeps no DDL rights.
SET XACT_ABORT ON;
SET ANSI_NULLS ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET ARITHABORT ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET QUOTED_IDENTIFIER ON;
SET NUMERIC_ROUNDABORT OFF;
BEGIN TRANSACTION;
IF SCHEMA_ID(N''llp_transfer'') IS NOT NULL THROW 52000, ''Existing llp_transfer schema'', 1;
IF NOT EXISTS (SELECT 1 FROM llp.schema_history WHERE schema_version = 1)
    THROW 52001, ''Baseline V001 is not applied'', 1;
EXEC(N''CREATE SCHEMA llp_transfer AUTHORIZATION dbo'');

CREATE TABLE llp_transfer.transfer_run (
    run_id uniqueidentifier NOT NULL,
    source_fingerprint char(64) COLLATE Latin1_General_100_BIN2 NOT NULL,
    manifest_hash char(64) COLLATE Latin1_General_100_BIN2 NOT NULL,
    status nvarchar(16) COLLATE Latin1_General_100_BIN2 NOT NULL,
    started_at datetimeoffset(6) NOT NULL,
    updated_at datetimeoffset(6) NOT NULL,
    finished_at datetimeoffset(6) NULL,
    reason_code nvarchar(64) COLLATE Latin1_General_100_BIN2 NULL,
    CONSTRAINT pk_transfer_run PRIMARY KEY (run_id),
    CONSTRAINT ck_transfer_run_status CHECK (status IN (''RUNNING'', ''TRANSFERRED'', ''VERIFIED'', ''FAILED''))
);

CREATE TABLE llp_transfer.transfer_checkpoint (
    run_id uniqueidentifier NOT NULL,
    ordinal int NOT NULL,
    table_name nvarchar(64) COLLATE Latin1_General_100_BIN2 NOT NULL,
    last_key nvarchar(200) COLLATE Latin1_General_100_BIN2 NULL,
    last_row_digest char(64) COLLATE Latin1_General_100_BIN2 NULL,
    rows_seen bigint NOT NULL DEFAULT 0,
    rows_inserted bigint NOT NULL DEFAULT 0,
    is_complete bit NOT NULL DEFAULT 0,
    updated_at datetimeoffset(6) NOT NULL,
    CONSTRAINT pk_transfer_checkpoint PRIMARY KEY (run_id, ordinal),
    CONSTRAINT fk_transfer_checkpoint_run FOREIGN KEY (run_id)
        REFERENCES llp_transfer.transfer_run (run_id),
    CONSTRAINT ck_transfer_checkpoint_counts CHECK (rows_seen >= 0 AND rows_inserted >= 0),
    CONSTRAINT ck_transfer_checkpoint_cursor CHECK (
        (last_key IS NULL AND last_row_digest IS NULL)
        OR (last_key IS NOT NULL AND last_row_digest IS NOT NULL))
);

CREATE TABLE llp_transfer.transfer_verification (
    run_id uniqueidentifier NOT NULL,
    verified_at datetimeoffset(6) NOT NULL,
    manifest_hash char(64) COLLATE Latin1_General_100_BIN2 NOT NULL,
    source_rows bigint NOT NULL,
    target_rows bigint NOT NULL,
    discrepancies bigint NOT NULL,
    CONSTRAINT pk_transfer_verification PRIMARY KEY (run_id),
    CONSTRAINT fk_transfer_verification_run FOREIGN KEY (run_id)
        REFERENCES llp_transfer.transfer_run (run_id),
    CONSTRAINT ck_transfer_verification_counts CHECK (
        source_rows >= 0 AND target_rows >= 0 AND discrepancies >= 0)
);

INSERT llp.schema_history(schema_version, script_digest) VALUES (2, ''20be24c1fa1822c70f4c77e3f3cce806d64cd05701d5e1d5338c1f25f3a4f04e'');
COMMIT TRANSACTION;
';
    EXEC sys.sp_executesql N'SET NOCOUNT ON;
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
