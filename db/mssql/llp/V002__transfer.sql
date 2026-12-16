-- SQL Server 2022. DBA package, never executed by Spring.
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
IF SCHEMA_ID(N'llp_transfer') IS NOT NULL THROW 52000, 'Existing llp_transfer schema', 1;
IF NOT EXISTS (SELECT 1 FROM llp.schema_history WHERE schema_version = 1)
    THROW 52001, 'Baseline V001 is not applied', 1;
EXEC(N'CREATE SCHEMA llp_transfer AUTHORIZATION dbo');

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
    CONSTRAINT ck_transfer_run_status CHECK (status IN ('RUNNING', 'TRANSFERRED', 'VERIFIED', 'FAILED'))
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

INSERT llp.schema_history(schema_version, script_digest) VALUES (2, '$(TransferDigest)');
COMMIT TRANSACTION;
