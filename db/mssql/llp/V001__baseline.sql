-- SQL Server 2022. DBA package, never executed by Spring.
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
IF SCHEMA_ID(N'llp') IS NOT NULL THROW 51000, 'Existing llp schema', 1;
EXEC(N'CREATE SCHEMA llp AUTHORIZATION dbo');

CREATE TABLE llp.prescription_lists (
    id uniqueidentifier NOT NULL,
    patient_id bigint NOT NULL,
    hospitalization_id uniqueidentifier NULL,
    department_id bigint NULL,
    document_name nvarchar(255) NULL,
    status nvarchar(32) COLLATE Latin1_General_100_BIN2 NOT NULL DEFAULT 'Saved',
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
    CONSTRAINT ck_prescription_day_parts CHECK (period IN ('morning','day','evening','night'))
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
    CONSTRAINT ck_vital_sign_entries CHECK (period IN ('morning','day','evening','night') AND pain_score BETWEEN 0 AND 10)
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
    created_at datetimeoffset(6) NOT NULL DEFAULT TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'),
    relay_status nvarchar(16) COLLATE Latin1_General_100_BIN2 NOT NULL DEFAULT 'PENDING',
    relay_attempts int NOT NULL DEFAULT 0,
    next_attempt_at datetimeoffset(6) NOT NULL DEFAULT TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'),
    lease_until datetimeoffset(6) NULL,
    delivered_at datetimeoffset(6) NULL,
    last_error_code nvarchar(100) NULL,
    CONSTRAINT pk_audit_outbox PRIMARY KEY (audit_id),
    CONSTRAINT ck_audit_outbox CHECK (ISJSON(payload) = 1 AND relay_attempts >= 0 AND relay_status IN ('PENDING','PROCESSING','DELIVERED','DEAD'))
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
    applied_at datetimeoffset(6) NOT NULL DEFAULT TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00')
);
INSERT llp.schema_history(schema_version, script_digest) VALUES (1, '$(ScriptDigest)');
COMMIT TRANSACTION;
