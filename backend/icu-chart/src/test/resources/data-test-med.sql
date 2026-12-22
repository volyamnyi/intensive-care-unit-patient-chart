-- Integration test seed: MED module tables in SQL Server schema llp.
-- Kept in SQL Server dialect; the medication sheet no longer has a PostgreSQL schema.

-- No SET NOCOUNT ON here: these scripts run on pooled medDataSource
-- connections, and a leaked NOCOUNT ON makes later Hibernate inserts return
-- update count -1 (false optimistic-lock failures).
SET NOCOUNT OFF;
SET QUOTED_IDENTIFIER ON;
SET ANSI_NULLS ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET ARITHABORT ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET NUMERIC_ROUNDABORT OFF;

-- Clean slate: delete children first so every test class starts from a known state.
DELETE FROM llp.prescription_executions;
DELETE FROM llp.prescription_day_parts;
DELETE FROM llp.prescription_signatures;
DELETE FROM llp.prescription_item_days;
DELETE FROM llp.prescription_items;
DELETE FROM llp.vital_sign_entries;
DELETE FROM llp.vital_sign_days;
DELETE FROM llp.vital_sign_lists;
DELETE FROM llp.prescription_lists;
DELETE FROM llp.drug_interaction_pairs;
DELETE FROM llp.drug_interaction_drugs;

INSERT INTO llp.prescription_lists (id, patient_id, department_id, document_name, status, editing_user_id, editing_started_at, created_at, created_by, updated_at, updated_by, version, is_deleted)
VALUES
('cccc0001-0001-0001-0001-000000000001', 1001, NULL, N'Test Prescription', N'Saved', NULL, NULL, SYSDATETIME(), 11, SYSDATETIME(), 11, 0, 0),
('cccc0002-0002-0002-0002-000000000002', 1002, NULL, N'Second Prescription', N'Finished', NULL, NULL, SYSDATETIME(), 11, SYSDATETIME(), 11, 0, 0);

INSERT INTO llp.prescription_items (id, list_id, medicine_name, medicine_method, regime, status, sort_order, created_at, created_by, updated_at, updated_by, version, is_deleted)
VALUES
('dddd0001-0001-0001-0001-000000000001', 'cccc0001-0001-0001-0001-000000000001', N'Aspirin', N'Пероральний', N'BID', N'Active', 0, SYSDATETIME(), 11, SYSDATETIME(), 11, 0, 0);

INSERT INTO llp.prescription_item_days (id, item_id, day_date, created_at, created_by, updated_at, updated_by, version)
VALUES
('eeee0001-0001-0001-0001-000000000001', 'dddd0001-0001-0001-0001-000000000001', CAST(SYSDATETIME() AS date), SYSDATETIME(), 11, SYSDATETIME(), 11, 0);

INSERT INTO llp.prescription_day_parts (id, day_id, period, dose, is_planned, is_completed, created_at, created_by, updated_at, updated_by, version)
VALUES
('ffff0001-0001-0001-0001-000000000001', 'eeee0001-0001-0001-0001-000000000001', N'morning', N'50mg', 0, 0, SYSDATETIME(), 11, SYSDATETIME(), 11, 0),
('ffff0002-0002-0002-0002-000000000002', 'eeee0001-0001-0001-0001-000000000001', N'day', N'25mg', 0, 0, SYSDATETIME(), 11, SYSDATETIME(), 11, 0),
('ffff0003-0003-0003-0003-000000000003', 'eeee0001-0001-0001-0001-000000000001', N'evening', NULL, 0, 0, SYSDATETIME(), 11, SYSDATETIME(), 11, 0),
('ffff0004-0004-0004-0004-000000000004', 'eeee0001-0001-0001-0001-000000000001', N'night', NULL, 0, 0, SYSDATETIME(), 11, SYSDATETIME(), 11, 0);

INSERT INTO llp.vital_sign_lists (id, prescription_list_id, created_at, created_by, updated_at, updated_by, version)
VALUES
('bbbb0001-0001-0001-0001-000000000001', 'cccc0001-0001-0001-0001-000000000001', SYSDATETIME(), 11, SYSDATETIME(), 11, 0);

INSERT INTO llp.vital_sign_days (id, vital_list_id, day_date, created_at, created_by, updated_at, updated_by, version)
VALUES
('bbbb0002-0002-0002-0002-000000000001', 'bbbb0001-0001-0001-0001-000000000001', CAST(SYSDATETIME() AS date), SYSDATETIME(), 11, SYSDATETIME(), 11, 0);

INSERT INTO llp.vital_sign_entries (id, day_id, period, temperature, systolic_bp, diastolic_bp, spo2, pulse, created_at, created_by, updated_at, updated_by, version)
VALUES
('bbbb0003-0003-0003-0003-000000000001', 'bbbb0002-0002-0002-0002-000000000001', N'morning', 36.6, 120, 80, 98, 72, SYSDATETIME(), 11, SYSDATETIME(), 11, 0),
('bbbb0004-0004-0004-0004-000000000001', 'bbbb0002-0002-0002-0002-000000000001', N'evening', NULL, NULL, NULL, NULL, NULL, SYSDATETIME(), 11, SYSDATETIME(), 11, 0);
