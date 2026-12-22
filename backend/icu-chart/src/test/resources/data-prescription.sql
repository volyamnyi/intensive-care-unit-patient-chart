-- Seed: 20 surgery (2001-2020) + 20 rehabilitation (2021-2040) patients
-- with randomly planned/completed prescription lists in SQL Server llp.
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

DECLARE @meds TABLE (
    idx int NOT NULL,
    name nvarchar(50) NOT NULL,
    method nvarchar(255) NOT NULL,
    dose nvarchar(20) NOT NULL
);
INSERT INTO @meds (idx, name, method, dose) VALUES
(1, N'Ceftriaxone', N'Внутрішньовенний', N'1g'),
(2, N'Dopamine', N'Внутрішньовенний', N'200mg'),
(3, N'Norepinephrine', N'Внутрішньовенний', N'4mcg'),
(4, N'Paracetamol', N'Пероральний', N'500mg'),
(5, N'Morphine', N'Внутрішньовенний', N'10mg'),
(6, N'Heparin', N'Підшкірний', N'5000IU'),
(7, N'NaCl 0.9%', N'Внутрішньовенний', N'500ml'),
(8, N'Metronidazole', N'Внутрішньовенний', N'500mg'),
(9, N'Omeprazole', N'Пероральний', N'40mg'),
(10, N'Midazolam', N'Внутрішньовенний', N'5mg'),
(11, N'Propofol', N'Внутрішньовенний', N'100mg'),
(12, N'Insulin', N'Підшкірний', N'4IU'),
(13, N'Fentanyl', N'Внутрішньовенний', N'50mcg'),
(14, N'Dexamethasone', N'Пероральний', N'8mg'),
(15, N'Pantoprazole', N'Пероральний', N'40mg'),
(16, N'Ondansetron', N'Внутрішньовенний', N'4mg'),
(17, N'Amlodipine', N'Пероральний', N'5mg'),
(18, N'Glucose 5%', N'Внутрішньовенний', N'500ml');

DECLARE @p_id bigint = 2001,
    @list_id uniqueidentifier,
    @item_id uniqueidentifier,
    @day_id uniqueidentifier,
    @part_id uniqueidentifier,
    @vitallist_id uniqueidentifier,
    @vitalday_id uniqueidentifier,
    @entry_id uniqueidentifier,
    @i int,
    @d int,
    @p_idx int,
    @drug_idx int,
    @items_count int,
    @med_name nvarchar(50),
    @med_method nvarchar(255),
    @med_dose nvarchar(20),
    @period nvarchar(8),
    @vital_period nvarchar(8),
    @is_planned bit,
    @is_completed bit,
    @dose_val nvarchar(20),
    @base_date date = CAST(SYSDATETIME() AS date);

WHILE @p_id <= 2040
BEGIN
    SET @list_id = NEWID();
    INSERT INTO llp.prescription_lists (id, patient_id, department_id, document_name, status, editing_user_id, editing_started_at, created_at, created_by, updated_at, updated_by, version, is_deleted)
    VALUES (@list_id, @p_id,
        CASE WHEN @p_id <= 2020 THEN 2 ELSE 1 END,
        CASE WHEN @p_id <= 2020 THEN N'Листок призначень - Хірургія'
             ELSE N'Листок призначень - Реабілітація' END,
        N'Saved', NULL, NULL, SYSDATETIME(), 11, SYSDATETIME(), 11, 0, 0);

    SET @items_count = 2 + (@p_id % 4);
    SET @i = 1;
    WHILE @i <= @items_count
    BEGIN
        SET @item_id = NEWID();
        SET @drug_idx = 1 + ((@p_id * 7 + @i * 3) % 18);
        SELECT @med_name = name, @med_method = method, @med_dose = dose
        FROM @meds WHERE idx = @drug_idx;

        INSERT INTO llp.prescription_items (id, list_id, medicine_name, medicine_method, regime, status, sort_order, created_at, created_by, updated_at, updated_by, version)
        VALUES (@item_id, @list_id, @med_name, @med_method, N'', N'Active', @i - 1, SYSDATETIME(), 11, SYSDATETIME(), 11, 0);

        SET @d = 0;
        WHILE @d <= 20
        BEGIN
            SET @day_id = NEWID();
            INSERT INTO llp.prescription_item_days (id, item_id, day_date, created_at, created_by, updated_at, updated_by, version)
            VALUES (@day_id, @item_id, DATEADD(day, @d, @base_date), SYSDATETIME(), 11, SYSDATETIME(), 11, 0);

            SET @p_idx = 1;
            WHILE @p_idx <= 4
            BEGIN
                SET @period = CASE @p_idx
                    WHEN 1 THEN N'morning'
                    WHEN 2 THEN N'day'
                    WHEN 3 THEN N'evening'
                    ELSE N'night' END;
                SET @part_id = NEWID();
                SET @is_planned = CASE WHEN ((@p_id * 13 + @d * 7 + @p_idx * 11) % 3) <> 0 THEN 1 ELSE 0 END;
                SET @is_completed = CASE WHEN @is_planned = 1
                    AND ((@p_id * 17 + @d * 5 + @p_idx * 3) % 4 = 0) THEN 1 ELSE 0 END;
                SET @dose_val = CASE WHEN @is_planned = 1 THEN @med_dose ELSE NULL END;

                INSERT INTO llp.prescription_day_parts (id, day_id, period, dose, is_planned, is_completed, is_planned_finished, is_completed_finished, created_at, created_by, updated_at, updated_by, version)
                VALUES (@part_id, @day_id, @period, @dose_val, @is_planned, @is_completed, 0, 0, SYSDATETIME(), 11, SYSDATETIME(), 11, 0);

                SET @p_idx += 1;
            END;
            SET @d += 1;
        END;
        SET @i += 1;
    END;

    SET @vitallist_id = NEWID();
    INSERT INTO llp.vital_sign_lists (id, prescription_list_id, created_at, created_by, updated_at, updated_by, version)
    VALUES (@vitallist_id, @list_id, SYSDATETIME(), 11, SYSDATETIME(), 11, 0);

    SET @d = 0;
    WHILE @d <= 20
    BEGIN
        SET @vitalday_id = NEWID();
        INSERT INTO llp.vital_sign_days (id, vital_list_id, day_date, created_at, created_by, updated_at, updated_by, version)
        VALUES (@vitalday_id, @vitallist_id, DATEADD(day, @d, @base_date), SYSDATETIME(), 11, SYSDATETIME(), 11, 0);

        SET @i = 1;
        WHILE @i <= 2
        BEGIN
            SET @entry_id = NEWID();
            SET @vital_period = CASE @i WHEN 1 THEN N'morning' ELSE N'evening' END;

            INSERT INTO llp.vital_sign_entries (id, day_id, period, temperature, systolic_bp, diastolic_bp, spo2, pulse, stool, pain_score, created_at, created_by, updated_at, updated_by, version)
            VALUES (@entry_id, @vitalday_id, @vital_period,
                CASE WHEN (@p_id + @d + @i) % 3 <> 0
                    THEN 36.0 + CAST(((@p_id * 11 + @d * 7 + @i * 3) % 20) AS decimal(4,1)) / 10.0
                    ELSE NULL END,
                CASE WHEN (@p_id + @d + @i) % 3 <> 0
                    THEN 100 + ((@p_id * 13 + @d * 5 + @i * 7) % 60)
                    ELSE NULL END,
                CASE WHEN (@p_id + @d + @i) % 3 <> 0
                    THEN 60 + ((@p_id * 7 + @d * 11 + @i * 5) % 40)
                    ELSE NULL END,
                CASE WHEN (@p_id + @d + @i) % 3 <> 0
                    THEN 92 + ((@p_id * 19 + @d * 3 + @i * 13) % 8)
                    ELSE NULL END,
                CASE WHEN (@p_id + @d + @i) % 3 <> 0
                    THEN 60 + ((@p_id * 23 + @d * 13 + @i * 17) % 50)
                    ELSE NULL END,
                CASE WHEN (@p_id + @d + @i) % 7 = 0 THEN N'normal' ELSE NULL END,
                CASE WHEN (@p_id + @d + @i) % 5 = 0
                    THEN ((@p_id * 3 + @d * 2 + @i) % 5)
                    ELSE NULL END,
                SYSDATETIME(), 11, SYSDATETIME(), 11, 0);

            SET @i += 1;
        END;
        SET @d += 1;
    END;

    SET @p_id += 1;
END;
GO
