-- Run in the intended database with metadata visibility and SELECT on llp.schema_history.
-- Read-only. One line per property. Compare with docker_parity_details.txt.
SET NOCOUNT ON;
SET QUOTED_IDENTIFIER ON;

WITH targets AS (
    SELECT t.object_id, s.name + '.' + t.name AS tbl
    FROM sys.tables t JOIN sys.schemas s ON s.schema_id = t.schema_id
    WHERE s.name IN ('llp', 'llp_transfer')
), details AS (
    SELECT CONCAT('DATABASE collation=', collation_name, ' compatibility=', compatibility_level,
                  ' RCSI=', is_read_committed_snapshot_on) AS line
    FROM sys.databases WHERE database_id = DB_ID()
    UNION ALL
    SELECT CONCAT('VERSION ', schema_version, ' ', script_digest COLLATE DATABASE_DEFAULT) FROM llp.schema_history
    UNION ALL
    SELECT CONCAT('TABLE ', tbl) FROM targets
    UNION ALL
    SELECT CONCAT('COLLATION ', tbl, '.', c.name, ' ', c.collation_name)
    FROM targets t JOIN sys.columns c ON c.object_id = t.object_id
    WHERE c.collation_name IS NOT NULL
    UNION ALL
    SELECT CONCAT('INDEX ', tbl, '.', CASE WHEN i.is_primary_key = 1 THEN '<PK>' ELSE i.name END,
                  ' disabled=', i.is_disabled, ' ignore_dup_key=', i.ignore_dup_key,
                  ' filter=', CASE WHEN i.has_filter = 0 THEN '-' ELSE COALESCE(i.filter_definition, '<hidden>') END)
    FROM targets t JOIN sys.indexes i ON i.object_id = t.object_id WHERE i.type > 0
    UNION ALL
    SELECT CONCAT('INCLUDE ', tbl, '.', i.name, ' ', COL_NAME(i.object_id, c.column_id))
    FROM targets t JOIN sys.indexes i ON i.object_id = t.object_id
    JOIN sys.index_columns c ON c.object_id = i.object_id AND c.index_id = i.index_id
    WHERE c.is_included_column = 1
    UNION ALL
    SELECT CONCAT('FK ', tbl, '.', f.name, ' disabled=', f.is_disabled, ' untrusted=', f.is_not_trusted,
                  ' delete=', f.delete_referential_action_desc COLLATE DATABASE_DEFAULT, ' update=', f.update_referential_action_desc COLLATE DATABASE_DEFAULT)
    FROM targets t JOIN sys.foreign_keys f ON f.parent_object_id = t.object_id
    UNION ALL
    SELECT CONCAT('CHECK ', tbl, '.', c.name, ' disabled=', c.is_disabled, ' untrusted=', c.is_not_trusted)
    FROM targets t JOIN sys.check_constraints c ON c.parent_object_id = t.object_id
    UNION ALL
    SELECT CONCAT('TRIGGER ', tbl, '.', tr.name, ' disabled=', tr.is_disabled,
                  ' sha256=', COALESCE(CONVERT(varchar(64), HASHBYTES('SHA2_256',
                  REPLACE(m.definition, CHAR(13), '')), 2), '<hidden>'))
    FROM targets t JOIN sys.triggers tr ON tr.parent_id = t.object_id
    LEFT JOIN sys.sql_modules m ON m.object_id = tr.object_id
)
SELECT line FROM details ORDER BY line COLLATE Latin1_General_100_BIN2;
