SET NOCOUNT ON;
SET XACT_ABORT ON;
SET QUOTED_IDENTIFIER ON;
IF DB_NAME()<>'LLPLab' OR NOT EXISTS (SELECT 1 FROM sys.extended_properties
    WHERE class=0 AND name='LLPLab' AND value='synthetic-v1')
    THROW 52040, 'Lab only', 1;
DECLARE @list uniqueidentifier=NEWID(), @item uniqueidentifier=NEWID(), @n int=0;
WHILE @n < 6
BEGIN
    BEGIN TRY
        BEGIN TRAN;
        INSERT llp.prescription_lists(id, patient_id) VALUES (@list,-100);
        INSERT llp.prescription_items(id,list_id,medicine_name,medicine_method)
            VALUES (@item,@list,N'Test',N'Внутрішньом’язовий');
        IF @n=0
        BEGIN
            UPDATE llp.prescription_items SET medicine_method=N'Пероральний' WHERE id=@item;
            ROLLBACK;
        END
        ELSE
        BEGIN
            IF @n=1 UPDATE llp.prescription_items SET medicine_method=NULL WHERE id=@item;
            ELSE INSERT llp.prescription_items(id,list_id,medicine_name,medicine_method) VALUES
                (NEWID(),@list,N'Test',N'Пероральний'),
                (NEWID(),@list,N'Test',CASE @n WHEN 2 THEN NULL WHEN 3 THEN N' '
                    WHEN 4 THEN N'IV' ELSE N'Пероральний ' END);
            THROW 52041, 'Invalid method accepted', 1;
        END;
    END TRY
    BEGIN CATCH
        IF XACT_STATE()<>0 ROLLBACK;
        IF @n=0 OR ERROR_NUMBER()<>52030 THROW;
    END CATCH;
    SET @n+=1;
END;
PRINT 'Administration route checks passed';
