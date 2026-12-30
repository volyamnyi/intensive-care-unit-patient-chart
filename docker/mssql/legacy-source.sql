-- Local LLPLab only. Source contract used by the old Java application.
IF DB_NAME() <> N'LLPLab' OR NOT EXISTS (SELECT 1 FROM sys.extended_properties
    WHERE class=0 AND name='LLPLab' AND value=N'synthetic-v1') THROW 52101,'Not LLPLab',1;
SET XACT_ABORT ON;
BEGIN TRAN;
IF OBJECT_ID(N'dbo.MedicineList') IS NULL
    CREATE TABLE dbo.MedicineList (
        MedicineListID int PRIMARY KEY, PatientRef int NOT NULL, DocumentName nvarchar(255),
        MedicineListCreationUser nvarchar(255), MedicineListCreationDate datetime2,
        ApprovedRowIndexes nvarchar(max));
IF OBJECT_ID(N'dbo.MedicineListItem') IS NULL
    CREATE TABLE dbo.MedicineListItem (
        MedicineListRef int NOT NULL REFERENCES dbo.MedicineList(MedicineListID),
        MedicineDetails nvarchar(max), VitalList nvarchar(max), Status nvarchar(255),
        MedicineListItemEditUser nvarchar(255), MedicineListItemEditDate datetime2);
GRANT SELECT ON dbo.MedicineList TO llp_test;
GRANT SELECT ON dbo.MedicineListItem TO llp_test;
GRANT SELECT, INSERT ON llp_import.legacy_sheet TO llp_test;
COMMIT;
