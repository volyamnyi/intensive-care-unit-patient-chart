SET NOCOUNT ON;
IF NOT EXISTS (SELECT 1 FROM llp.schema_history WHERE schema_version=3 AND script_digest='$(MethodDigest)')
    OR NOT EXISTS (SELECT 1 FROM sys.triggers WHERE object_id=OBJECT_ID(N'llp.require_medicine_method')
        AND parent_id=OBJECT_ID(N'llp.prescription_items') AND is_disabled=0)
    THROW 52032, 'Missing V003 administration route validation', 1;
IF NOT EXISTS (SELECT 1 FROM llp.schema_history WHERE schema_version=1 AND script_digest='$(ScriptDigest)')
    THROW 51001, 'Unexpected baseline digest', 1;
IF NOT EXISTS (SELECT 1 FROM llp.schema_history WHERE schema_version=2 AND script_digest='$(TransferDigest)')
    THROW 51008, 'Unexpected transfer digest', 1;
IF (SELECT COUNT(*) FROM sys.tables WHERE schema_id=SCHEMA_ID('llp_transfer')) <> 3
    THROW 51009, 'Unexpected transfer table count', 1;
IF (SELECT COUNT(*) FROM sys.foreign_keys WHERE schema_id=SCHEMA_ID('llp_transfer')
    AND is_disabled=0 AND is_not_trusted=0) <> 2
    THROW 51010, 'Unexpected transfer FK count', 1;
IF (SELECT COUNT(*) FROM sys.check_constraints WHERE schema_id=SCHEMA_ID('llp_transfer')
    AND is_disabled=0 AND is_not_trusted=0) <> 4
    THROW 51011, 'Unexpected transfer check count', 1;
IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID('llp_transfer.transfer_checkpoint')
    AND name='pk_transfer_checkpoint')
    THROW 51012, 'Missing transfer checkpoint key', 1;
IF (SELECT COUNT(*) FROM sys.tables WHERE schema_id=SCHEMA_ID('llp')) <> 14
    THROW 51002, 'Unexpected table count', 1;
IF (SELECT COUNT(*) FROM sys.foreign_keys WHERE schema_id=SCHEMA_ID('llp')
    AND is_disabled=0 AND is_not_trusted=0) <> 8
    THROW 51003, 'Unexpected FK count', 1;
IF (SELECT COUNT(*) FROM sys.check_constraints WHERE schema_id=SCHEMA_ID('llp')
    AND is_disabled=0 AND is_not_trusted=0) <> 4
    THROW 51004, 'Unexpected check count', 1;
IF (SELECT COUNT(*) FROM sys.indexes i JOIN sys.tables t ON t.object_id=i.object_id
    WHERE t.schema_id=SCHEMA_ID('llp') AND i.index_id>0 AND i.is_disabled=0) <> 29
    THROW 51005, 'Unexpected index count', 1;
IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID('llp.prescription_item_days')
    AND name='uq_prescription_item_days_item_date' AND has_filter=1 AND is_unique=1)
    THROW 51006, 'Missing active day uniqueness', 1;

IF NOT EXISTS (SELECT 1 FROM sys.columns WHERE object_id=OBJECT_ID('llp.catalog_metadata')
    AND name='setting_key' AND collation_name='Latin1_General_100_BIN2')
    THROW 51013, 'Unexpected catalog key collation', 1;

-- The image-specific catalog signature is only applicable to the marked Docker lab.
IF EXISTS (SELECT 1 FROM sys.extended_properties WHERE class=0 AND name='LLPLab' AND value=N'synthetic-v1')
BEGIN
DECLARE @catalog nvarchar(max);
WITH structure AS (
    SELECT CONCAT('column|',t.name,'|',c.column_id,'|',c.name,'|',TYPE_NAME(c.user_type_id),'|',
                  c.max_length,'|',c.precision,'|',c.scale,'|',c.is_nullable,'|',c.is_identity,'|',
                  c.is_computed,'|',c.collation_name,'|',d.definition) AS entry
    FROM sys.tables t JOIN sys.columns c ON t.object_id=c.object_id
    LEFT JOIN sys.default_constraints d ON d.object_id=c.default_object_id
    WHERE t.schema_id=SCHEMA_ID('llp')
      AND NOT (t.name='prescription_items' AND c.name='medicine_category_name') -- checked by verify-category.sql
    UNION ALL
    SELECT CONCAT('key|',t.name,'|',IIF(i.is_primary_key=1,'PK',i.name),'|',i.is_unique,'|',i.type_desc,'|',
                  i.filter_definition,'|',k.key_ordinal,'|',c.name,'|',k.is_descending_key,'|',k.is_included_column)
    FROM sys.tables t JOIN sys.indexes i ON t.object_id=i.object_id
    JOIN sys.index_columns k ON i.object_id=k.object_id AND i.index_id=k.index_id
    JOIN sys.columns c ON c.object_id=k.object_id AND c.column_id=k.column_id
    WHERE t.schema_id=SCHEMA_ID('llp')
    UNION ALL
    SELECT CONCAT('fk|',OBJECT_NAME(f.parent_object_id),'|',COL_NAME(f.parent_object_id,k.parent_column_id),
                  '|',OBJECT_SCHEMA_NAME(f.referenced_object_id),'|',OBJECT_NAME(f.referenced_object_id),'|',
                  COL_NAME(f.referenced_object_id,k.referenced_column_id),'|',f.delete_referential_action,'|',
                  f.update_referential_action)
    FROM sys.foreign_keys f JOIN sys.foreign_key_columns k ON f.object_id=k.constraint_object_id
    WHERE f.schema_id=SCHEMA_ID('llp')
    UNION ALL
    SELECT CONCAT('check|',OBJECT_NAME(parent_object_id),'|',definition)
    FROM sys.check_constraints WHERE schema_id=SCHEMA_ID('llp')
)
SELECT @catalog=STRING_AGG(CONVERT(nvarchar(max),entry) COLLATE Latin1_General_100_BIN2,NCHAR(10))
    WITHIN GROUP (ORDER BY entry COLLATE Latin1_General_100_BIN2) FROM structure;
DECLARE @signature char(64)=CONVERT(char(64),HASHBYTES('SHA2_256',@catalog),2);
IF @signature IS NULL OR @signature <> '13D0CC5F8713333203E46A7236DA7E2648F90BB09FAC85CFB1198C974713BFE3'
    THROW 51007, 'LLP catalog drift: compare columns, defaults, keys, collation and checks', 1;
END;
PRINT 'LLP baseline verified';
