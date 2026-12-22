-- Existing records retain their exact original method, including NULL.
SET XACT_ABORT ON;
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
BEGIN TRANSACTION;
IF NOT EXISTS (SELECT 1 FROM llp.schema_history WHERE schema_version=2 AND script_digest='$(TransferDigest)')
    THROW 52031, 'Expected LLP V002', 1;
EXEC(N'CREATE TRIGGER llp.require_medicine_method ON llp.prescription_items
AFTER INSERT, UPDATE AS
BEGIN
    SET NOCOUNT ON;
    IF NOT UPDATE(medicine_method) RETURN;
    IF EXISTS (
        SELECT 1 FROM inserted i LEFT JOIN deleted d ON d.id=i.id
        WHERE (d.id IS NULL OR ISNULL(DATALENGTH(i.medicine_method),-1) <> ISNULL(DATALENGTH(d.medicine_method),-1)
            OR i.medicine_method COLLATE Latin1_General_100_BIN2 <> d.medicine_method)
          AND (i.medicine_method IS NULL OR DATALENGTH(i.medicine_method) <> DATALENGTH(RTRIM(i.medicine_method))
            OR i.medicine_method COLLATE Latin1_General_100_BIN2 NOT IN (
                N''Пероральний'',
                N''Сублінгвальний'',
                N''Букальний (защічний)'',
                N''Ректальний'',
                N''Гастроентеральний (через зонд)'',
                N''Внутрішньовенний'',
                N''Внутрішньом’язовий'',
                N''Підшкірний'',
                N''Внутрішньошкірний'',
                N''Внутрішньоартеріальний'',
                N''Інтратекальний'',
                N''Епідуральний'',
                N''Внутрішньокістковий'',
                N''Внутрішньосуглобовий'',
                N''Внутрішньоплевральний'',
                N''Внутрішньочеревний (інтраперитонеальний)'',
                N''Нашкірний'',
                N''Трансдермальний'',
                N''Інгаляційний'',
                N''Назальний (інтраназальний)'',
                N''Очний'',
                N''Вушний'',
                N''Вагінальний'',
                N''Уретральний''
            ))
    ) THROW 52030, ''Choose a valid administration route'', 1;
END;');
INSERT llp.schema_history(schema_version, script_digest) VALUES (3, '$(MethodDigest)');
COMMIT TRANSACTION;
