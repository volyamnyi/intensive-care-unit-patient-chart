-- Read-only export for llp-lab-mssql-1. Keep the server projection unchanged.
-- Each result row is a quoted CSV field. Export without a header or extra quoting.
SET NOCOUNT ON;
SET QUOTED_IDENTIFIER ON;
IF DB_NAME() <> N'LLPLab' OR NOT EXISTS (
    SELECT 1 FROM sys.extended_properties
    WHERE class = 0 AND name = N'LLPLab' AND value = N'synthetic-v1'
) THROW 51020, 'Expected synthetic LLPLab database', 1;
WITH TargetTables AS (
    SELECT
        t.object_id,
        s.name AS schema_name,
        t.name AS table_name
    FROM sys.tables t
    JOIN sys.schemas s ON t.schema_id = s.schema_id
    WHERE (s.name + '.' + t.name) IN (
        'llp.audit_outbox',
        'llp.catalog_metadata',
        'llp.drug_interaction_drugs',
        'llp.drug_interaction_pairs',
        'llp.prescription_day_parts',
        'llp.prescription_executions',
        'llp.prescription_item_days',
        'llp.prescription_items',
        'llp.prescription_lists',
        'llp.prescription_signatures',
        'llp.schema_history',
        'llp.vital_sign_days',
        'llp.vital_sign_entries',
        'llp.vital_sign_lists',
        'llp_transfer.transfer_checkpoint',
        'llp_transfer.transfer_run',
        'llp_transfer.transfer_verification'
    )
), TableDefinitions AS (
SELECT t.schema_name, t.table_name,
    'CREATE TABLE ' + QUOTENAME(t.schema_name) + '.' + QUOTENAME(t.table_name) + ' (' + CHAR(13) + CHAR(10) +
    -- Колонки
    STUFF((
        SELECT ',' + CHAR(13) + CHAR(10) + '    ' + QUOTENAME(c.name) + ' ' +
            UPPER(tp.name) +
            CASE
                WHEN tp.name IN ('varchar', 'char', 'varbinary', 'binary')
                    THEN '(' + CASE WHEN c.max_length = -1 THEN 'MAX' ELSE CAST(c.max_length AS VARCHAR(10)) END + ')'
                WHEN tp.name IN ('nvarchar', 'nchar')
                    THEN '(' + CASE WHEN c.max_length = -1 THEN 'MAX' ELSE CAST(c.max_length / 2 AS VARCHAR(10)) END + ')'
                WHEN tp.name IN ('decimal', 'numeric')
                    THEN '(' + CAST(c.precision AS VARCHAR(10)) + ',' + CAST(c.scale AS VARCHAR(10)) + ')'
                WHEN tp.name IN ('datetime2', 'datetimeoffset', 'time')
                    THEN '(' + CAST(c.scale AS VARCHAR(10)) + ')'
                ELSE ''
            END +
            ISNULL(' IDENTITY(' + CAST(ic.seed_value AS VARCHAR(20)) + ',' + CAST(ic.increment_value AS VARCHAR(20)) + ')', '') +
            CASE WHEN c.is_nullable = 0 THEN ' NOT NULL' ELSE ' NULL' END +
            ISNULL(' CONSTRAINT ' + QUOTENAME(dc.name) + ' DEFAULT ' + dc.definition, '')
        FROM sys.columns c
        JOIN sys.types tp ON c.user_type_id = tp.user_type_id
        LEFT JOIN sys.identity_columns ic ON c.object_id = ic.object_id AND c.column_id = ic.column_id
        LEFT JOIN sys.default_constraints dc ON c.default_object_id = dc.object_id
        WHERE c.object_id = t.object_id
        ORDER BY c.column_id
        FOR XML PATH(''), TYPE
    ).value('.', 'NVARCHAR(MAX)'), 1, 3, '') +
    -- Primary Key та Unique обмеження
    ISNULL((
        SELECT ',' + CHAR(13) + CHAR(10) + '    CONSTRAINT ' + QUOTENAME(kc.name) +
            CASE WHEN kc.type = 'PK' THEN ' PRIMARY KEY ' ELSE ' UNIQUE ' END +
            i.type_desc + ' (' +
            STUFF((
                SELECT ', ' + QUOTENAME(col.name) + CASE WHEN ic.is_descending_key = 1 THEN ' DESC' ELSE ' ASC' END
                FROM sys.index_columns ic
                JOIN sys.columns col ON ic.object_id = col.object_id AND ic.column_id = col.column_id
                WHERE ic.object_id = i.object_id AND ic.index_id = i.index_id AND ic.is_included_column = 0
                ORDER BY ic.key_ordinal
                FOR XML PATH(''), TYPE
            ).value('.', 'NVARCHAR(MAX)'), 1, 2, '') + ')'
        FROM sys.key_constraints kc
        JOIN sys.indexes i ON kc.parent_object_id = i.object_id AND kc.unique_index_id = i.index_id
        WHERE kc.parent_object_id = t.object_id
        ORDER BY kc.type, kc.name
        FOR XML PATH(''), TYPE
    ).value('.', 'NVARCHAR(MAX)'), '') +
    -- Foreign Keys
    ISNULL((
        SELECT ',' + CHAR(13) + CHAR(10) + '    CONSTRAINT ' + QUOTENAME(fk.name) + ' FOREIGN KEY (' +
            STUFF((
                SELECT ', ' + QUOTENAME(col.name)
                FROM sys.foreign_key_columns fkc
                JOIN sys.columns col ON fkc.parent_object_id = col.object_id AND fkc.parent_column_id = col.column_id
                WHERE fkc.constraint_object_id = fk.object_id
                ORDER BY fkc.constraint_column_id
                FOR XML PATH(''), TYPE
            ).value('.', 'NVARCHAR(MAX)'), 1, 2, '') + ') REFERENCES ' +
            QUOTENAME(rs.name) + '.' + QUOTENAME(rt.name) + ' (' +
            STUFF((
                SELECT ', ' + QUOTENAME(rcol.name)
                FROM sys.foreign_key_columns fkc
                JOIN sys.columns rcol ON fkc.referenced_object_id = rcol.object_id AND fkc.referenced_column_id = rcol.column_id
                WHERE fkc.constraint_object_id = fk.object_id
                ORDER BY fkc.constraint_column_id
                FOR XML PATH(''), TYPE
            ).value('.', 'NVARCHAR(MAX)'), 1, 2, '') + ')'
        FROM sys.foreign_keys fk
        JOIN sys.tables rt ON fk.referenced_object_id = rt.object_id
        JOIN sys.schemas rs ON rt.schema_id = rs.schema_id
        WHERE fk.parent_object_id = t.object_id
        ORDER BY fk.name
        FOR XML PATH(''), TYPE
    ).value('.', 'NVARCHAR(MAX)'), '') +
    -- Check обмеження
    ISNULL((
        SELECT ',' + CHAR(13) + CHAR(10) + '    CONSTRAINT ' + QUOTENAME(cc.name) + ' CHECK ' + cc.definition
        FROM sys.check_constraints cc
        WHERE cc.parent_object_id = t.object_id
        ORDER BY cc.name
        FOR XML PATH(''), TYPE
    ).value('.', 'NVARCHAR(MAX)'), '') +
    CHAR(13) + CHAR(10) + ');' +
    -- Індекси
    ISNULL((
        SELECT CHAR(13) + CHAR(10) + 'CREATE ' +
            CASE WHEN i.is_unique = 1 THEN 'UNIQUE ' ELSE '' END +
            i.type_desc + ' INDEX ' + QUOTENAME(i.name) + ' ON ' +
            QUOTENAME(t.schema_name) + '.' + QUOTENAME(t.table_name) + ' (' +
            STUFF((
                SELECT ', ' + QUOTENAME(col.name) + CASE WHEN ic.is_descending_key = 1 THEN ' DESC' ELSE ' ASC' END
                FROM sys.index_columns ic
                JOIN sys.columns col ON ic.object_id = col.object_id AND ic.column_id = col.column_id
                WHERE ic.object_id = i.object_id AND ic.index_id = i.index_id AND ic.is_included_column = 0
                ORDER BY ic.key_ordinal
                FOR XML PATH(''), TYPE
            ).value('.', 'NVARCHAR(MAX)'), 1, 2, '') + ');'
        FROM sys.indexes i
        WHERE i.object_id = t.object_id
          AND i.is_primary_key = 0
          AND i.is_unique_constraint = 0
          AND i.type > 0
        ORDER BY i.name
        FOR XML PATH(''), TYPE
    ).value('.', 'NVARCHAR(MAX)'), '') AS table_ddl
FROM TargetTables t
)
SELECT N'"' + REPLACE(REPLACE(table_ddl, CHAR(13) + CHAR(10), N' '), N'"', N'""') + N'"' AS csv_row
FROM TableDefinitions
ORDER BY schema_name, table_name;
