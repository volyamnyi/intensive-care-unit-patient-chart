-- Adapted from V001 and install.sql for H2 in SQL Server mode.
CREATE SCHEMA dbo;
CREATE SCHEMA llp;
CREATE SCHEMA llp_import;
CREATE TABLE llp.schema_history(schema_version int);
INSERT INTO llp.schema_history VALUES(4);
CREATE TABLE dbo.MedicineList(MedicineListID int PRIMARY KEY, PatientRef int, DocumentName varchar, MedicineListCreationUser varchar, MedicineListCreationDate datetime2, ApprovedRowIndexes varchar);
CREATE TABLE dbo.MedicineListItem(MedicineListRef int, MedicineDetails varchar, VitalList varchar, Status varchar, MedicineListItemEditUser varchar, MedicineListItemEditDate datetime2);
CREATE TABLE llp.prescription_lists (
    id uniqueidentifier NOT NULL,
    patient_id bigint NOT NULL,
    hospitalization_id uniqueidentifier NULL,
    department_id bigint NULL,
    document_name nvarchar(255) NULL,
    status nvarchar(32) NOT NULL DEFAULT 'Saved',
    editing_user_id uniqueidentifier NULL,
    editing_started_at datetime2(6) NULL,
    created_at datetime2(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by bigint NOT NULL DEFAULT 0,
    updated_at datetime2(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by bigint NOT NULL DEFAULT 0,
    version int NOT NULL DEFAULT 0,
    is_deleted int NULL DEFAULT 0,
    CONSTRAINT pk_prescription_lists PRIMARY KEY (id)
);

CREATE TABLE llp.prescription_items (
    id uniqueidentifier NOT NULL,
    list_id uniqueidentifier NOT NULL,
    medicine_name nvarchar(500) NOT NULL,
    medicine_method nvarchar(255) NULL,
    regime nvarchar(255) NULL,
    status nvarchar(32) NULL,
    sort_order int NULL DEFAULT 0,
    created_at datetime2(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by bigint NOT NULL DEFAULT 0,
    updated_at datetime2(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by bigint NOT NULL DEFAULT 0,
    version int NOT NULL DEFAULT 0,
    is_deleted int NULL DEFAULT 0,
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
    created_at datetime2(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by bigint NOT NULL DEFAULT 0,
    updated_at datetime2(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by bigint NOT NULL DEFAULT 0,
    version int NOT NULL DEFAULT 0,
    is_deleted int NULL DEFAULT 0,
    CONSTRAINT pk_prescription_item_days PRIMARY KEY (id),
    CONSTRAINT fk_prescription_item_days FOREIGN KEY (item_id) REFERENCES llp.prescription_items(id)
);

CREATE TABLE llp.prescription_day_parts (
    id uniqueidentifier NOT NULL,
    day_id uniqueidentifier NOT NULL,
    period nvarchar(8) NOT NULL,
    dose nvarchar(100) NULL,
    is_planned int NULL DEFAULT 0,
    is_planned_finished int NULL DEFAULT 0,
    is_completed int NULL DEFAULT 0,
    is_completed_finished int NULL DEFAULT 0,
    doctor_name nvarchar(255) NULL,
    nurse_name nvarchar(255) NULL,
    created_at datetime2(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by bigint NOT NULL DEFAULT 0,
    updated_at datetime2(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by bigint NOT NULL DEFAULT 0,
    version int NOT NULL DEFAULT 0,
    is_deleted int NULL DEFAULT 0,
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
    status nvarchar(32) NULL,
    requires_2p_auth int NULL DEFAULT 0,
    second_person_id uniqueidentifier NULL,
    comment nvarchar(max) NULL,
    created_at datetime2(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by bigint NOT NULL DEFAULT 0,
    updated_at datetime2(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by bigint NOT NULL DEFAULT 0,
    version int NOT NULL DEFAULT 0,
    is_deleted int NULL DEFAULT 0,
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
    signed_at datetime2(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    hash nvarchar(255) NULL,
    status nvarchar(32) NULL,
    created_at datetime2(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by bigint NOT NULL DEFAULT 0,
    updated_at datetime2(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by bigint NOT NULL DEFAULT 0,
    version int NOT NULL DEFAULT 0,
    is_deleted int NULL DEFAULT 0,
    CONSTRAINT pk_prescription_signatures PRIMARY KEY (id),
    CONSTRAINT fk_prescription_signatures FOREIGN KEY (item_id) REFERENCES llp.prescription_items(id)
);

CREATE TABLE llp.vital_sign_lists (
    id uniqueidentifier NOT NULL,
    prescription_list_id uniqueidentifier NOT NULL,
    created_at datetime2(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by bigint NOT NULL DEFAULT 0,
    updated_at datetime2(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by bigint NOT NULL DEFAULT 0,
    version int NOT NULL DEFAULT 0,
    is_deleted int NULL DEFAULT 0,
    CONSTRAINT pk_vital_sign_lists PRIMARY KEY (id),
    CONSTRAINT fk_vital_sign_lists FOREIGN KEY (prescription_list_id) REFERENCES llp.prescription_lists(id)
);

CREATE TABLE llp.vital_sign_days (
    id uniqueidentifier NOT NULL,
    vital_list_id uniqueidentifier NOT NULL,
    day_date date NOT NULL,
    created_at datetime2(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by bigint NOT NULL DEFAULT 0,
    updated_at datetime2(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by bigint NOT NULL DEFAULT 0,
    version int NOT NULL DEFAULT 0,
    is_deleted int NULL DEFAULT 0,
    CONSTRAINT pk_vital_sign_days PRIMARY KEY (id),
    CONSTRAINT fk_vital_sign_days FOREIGN KEY (vital_list_id) REFERENCES llp.vital_sign_lists(id)
);

CREATE TABLE llp.vital_sign_entries (
    id uniqueidentifier NOT NULL,
    day_id uniqueidentifier NOT NULL,
    period nvarchar(8) NOT NULL,
    temperature decimal(4,1) NULL,
    systolic_bp int NULL,
    diastolic_bp int NULL,
    spo2 int NULL,
    pulse int NULL,
    stool nvarchar(50) NULL,
    pain_score int NULL,
    created_at datetime2(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by bigint NOT NULL DEFAULT 0,
    updated_at datetime2(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by bigint NOT NULL DEFAULT 0,
    version int NOT NULL DEFAULT 0,
    is_deleted int NULL DEFAULT 0,
    CONSTRAINT pk_vital_sign_entries PRIMARY KEY (id),
    CONSTRAINT fk_vital_sign_entries FOREIGN KEY (day_id) REFERENCES llp.vital_sign_days(id),
    CONSTRAINT ck_vital_sign_entries CHECK (period IN ('morning','day','evening','night') AND pain_score BETWEEN 0 AND 10)
);


CREATE TABLE llp_import.legacy_sheet (
    source_id int NOT NULL,
    revision_id bigint GENERATED ALWAYS AS IDENTITY,
    PRIMARY KEY(source_id,revision_id),
    patient_id bigint NOT NULL,
    target_id uniqueidentifier NOT NULL UNIQUE REFERENCES llp.prescription_lists(id),
    source_digest char(64) NOT NULL,
    source_json nvarchar(max) NOT NULL,
    imported_at datetime2(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    imported_by nvarchar(128) NOT NULL DEFAULT 'test',
    run_id uniqueidentifier NOT NULL
);
