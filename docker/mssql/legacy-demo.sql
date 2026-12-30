-- Synthetic example only, no patient data. Never reuse a requested real document ID.
IF DB_NAME() <> N'LLPLab' OR NOT EXISTS (SELECT 1 FROM sys.extended_properties
    WHERE class=0 AND name='LLPLab' AND value=N'synthetic-v1') THROW 52101,'Not LLPLab',1;
SET XACT_ABORT ON;
BEGIN TRAN;
IF NOT EXISTS (SELECT 1 FROM dbo.MedicineList WITH (UPDLOCK,HOLDLOCK) WHERE MedicineListID=900001)
BEGIN
    DECLARE @part nvarchar(max)=N'{"medicineDose":"","isPlanned":false,"isPlannedAndFinished":false,"isCompleted":false,"isCompletedAndFinished":false}';
    DECLARE @rows nvarchar(max)=N'[{"medicineName":"Тестовий запис LLPLab","medicineMethod":"Пероральний","status":"Active","medicineDetails":[{"date":"2026-01-01","morning":'
        +@part+N',"day":'+@part+N',"evening":'+@part+N',"night":'+@part+N'}]}]';
    INSERT dbo.MedicineList(MedicineListID,PatientRef,DocumentName,MedicineListCreationUser,MedicineListCreationDate,ApprovedRowIndexes)
        VALUES(900001,10101,N'LLPLab — тест імпорту','LLPLab','20260101',N'[]');
    INSERT dbo.MedicineListItem(MedicineListRef,MedicineDetails,VitalList,Status,MedicineListItemEditUser,MedicineListItemEditDate)
        VALUES(900001,@rows,N'{"vitalList":[{"date":"2026-01-01","morning":{},"evening":{}}]}','Finished','LLPLab','20260101');
END
ELSE IF NOT EXISTS (SELECT 1 FROM dbo.MedicineList WHERE MedicineListID=900001 AND PatientRef=10101 AND MedicineListCreationUser='LLPLab')
    THROW 52102,'Demo ID already in use',1;
COMMIT;
