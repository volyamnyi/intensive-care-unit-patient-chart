IF NOT EXISTS (SELECT 1 FROM llp.schema_history WHERE schema_version=4 AND script_digest='$(CategoryDigest)')
    OR NOT EXISTS (SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID('llp.prescription_items')
        AND name='medicine_category_name' AND TYPE_NAME(user_type_id)='nvarchar' AND max_length=510
        AND is_nullable=1 AND is_computed=0 AND default_object_id=0)
    THROW 52042, 'Unexpected V004 medicine category snapshot', 1;

-- The report reads the stored plan and actual administrations. Check the
-- contract on both installation profiles, including databases upgraded from v3.
IF (SELECT COUNT(*) FROM llp.schema_history) <> 4
    THROW 52043, 'Expected exactly LLP schema versions 1 through 4', 1;
IF EXISTS (
    SELECT 1
    FROM (VALUES
        ('prescription_lists',      'patient_id',          'bigint',           8),
        ('prescription_lists',      'hospitalization_id',  'uniqueidentifier',16),
        ('prescription_items',      'medicine_name',       'nvarchar',      1000),
        ('prescription_items',      'medicine_method',     'nvarchar',       510),
        ('prescription_items',      'medicine_category_id','bigint',           8),
        ('prescription_items',      'regime',              'nvarchar',       510),
        ('prescription_item_days',  'day_date',            'date',             3),
        ('prescription_day_parts',  'period',              'nvarchar',        16),
        ('prescription_day_parts',  'dose',                'nvarchar',       200),
        ('prescription_day_parts',  'is_planned',          'bit',              1),
        ('prescription_day_parts',  'is_planned_finished', 'bit',              1),
        ('prescription_day_parts',  'is_completed',        'bit',              1),
        ('prescription_day_parts',  'is_completed_finished','bit',             1),
        ('prescription_executions', 'status',              'nvarchar',        64),
        ('prescription_executions', 'actual_dose',         'nvarchar',       200),
        ('prescription_executions', 'administered_at',     'datetime2',        8)
    ) AS expected(table_name, column_name, type_name, bytes)
    WHERE NOT EXISTS (
        SELECT 1 FROM sys.columns c
        WHERE c.object_id=OBJECT_ID(N'llp.' + expected.table_name, N'U')
          AND c.name=expected.column_name AND TYPE_NAME(c.user_type_id)=expected.type_name
          AND c.max_length=expected.bytes AND c.is_computed=0
          AND (expected.type_name <> 'datetime2' OR c.scale=6)
    )
) THROW 52044, 'Unexpected LLP prescription or administration columns for antibiotic reporting', 1;
