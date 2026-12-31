-- Import extension for LLP v4. Run once after install.sql, before deploying the updated importer.
SET XACT_ABORT ON;
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
BEGIN TRANSACTION;
IF OBJECT_ID(N'llp_import.legacy_sheet', N'U') IS NULL
    OR OBJECT_ID(N'llp.require_medicine_method', N'TR') IS NULL
    OR NOT EXISTS (SELECT 1 FROM llp.schema_history WHERE schema_version=4)
    OR (SELECT MAX(schema_version) FROM llp.schema_history) <> 4
    THROW 52103, 'Install the import ledger on LLP v4 first', 1;
EXEC(N'ALTER TRIGGER llp.require_medicine_method ON llp.prescription_items
AFTER INSERT, UPDATE AS
BEGIN
    SET NOCOUNT ON;
    IF NOT UPDATE(medicine_method) RETURN;
    IF EXISTS (
        SELECT 1 FROM inserted i LEFT JOIN deleted d ON d.id=i.id
        WHERE (d.id IS NULL OR ISNULL(DATALENGTH(i.medicine_method),-1) <> ISNULL(DATALENGTH(d.medicine_method),-1)
            OR i.medicine_method COLLATE Latin1_General_100_BIN2 <> d.medicine_method)
          AND NOT (d.id IS NULL AND i.medicine_method IS NOT NULL
              AND i.medicine_method COLLATE Latin1_General_100_BIN2 = N''Потребує уточнення''
              AND DATALENGTH(i.medicine_method) = DATALENGTH(N''Потребує уточнення'')
              AND EXISTS (SELECT 1 FROM llp_import.legacy_sheet m WHERE m.target_id=i.list_id))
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

IF OBJECT_ID(N'llp.block_pending_route_execution', N'TR') IS NULL
    EXEC(N'CREATE TRIGGER llp.block_pending_route_execution ON llp.prescription_executions AFTER INSERT AS RETURN;');
EXEC(N'ALTER TRIGGER llp.block_pending_route_execution ON llp.prescription_executions
AFTER INSERT, UPDATE AS
BEGIN
    SET NOCOUNT ON;
    IF NOT UPDATE(day_part_id) RETURN;
    IF EXISTS (
        SELECT 1 FROM inserted e
        JOIN llp.prescription_day_parts p ON p.id=e.day_part_id
        JOIN llp.prescription_item_days d ON d.id=p.day_id
        JOIN llp.prescription_items i ON i.id=d.item_id
        WHERE i.medicine_method=N''Потребує уточнення''
    ) THROW 52104, ''Route requires physician confirmation'', 1;
END;');
COMMIT TRANSACTION;
