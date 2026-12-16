-- psql -X -v ON_ERROR_STOP=1 -f source-audit.sql on the approved medication source.
-- Aggregate output only. No patient, actor, clinical payload or object identifier values.
\set ON_ERROR_STOP on
BEGIN TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY;
SET LOCAL statement_timeout = '60s';
SELECT format(
    'SELECT %L AS relation_name, count(*) AS total, count(DISTINCT %I) AS keys, '
    'pg_total_relation_size(%L::regclass) AS bytes FROM public.%I',
    t, CASE WHEN t = 'audit_outbox' THEN 'audit_id' ELSE 'id' END, 'public.' || t, t)
FROM unnest(ARRAY[
    'prescription_lists',
    'prescription_items',
    'prescription_item_days',
    'prescription_day_parts',
    'prescription_executions',
    'prescription_signatures',
    'vital_sign_lists',
    'vital_sign_days',
    'vital_sign_entries',
    'drug_interaction_drugs',
    'drug_interaction_pairs',
    'audit_outbox'
]) AS names(t)
\gexec

SELECT count(*) AS patients_with_multiple_open_lists FROM (
    SELECT patient_id FROM public.prescription_lists
    WHERE is_deleted = false AND status <> 'Finished'
    GROUP BY patient_id HAVING count(*) > 1
) conflicts;
SELECT count(*) AS duplicate_live_periods FROM (
    SELECT day_id, period FROM public.prescription_day_parts
    WHERE is_deleted = false GROUP BY day_id, period HAVING count(*) > 1
) conflicts;
SELECT relay_status, count(*) FROM public.audit_outbox GROUP BY relay_status;
SELECT count(*) AS unvalidated_constraints FROM pg_constraint
WHERE connamespace = 'public'::regnamespace AND NOT convalidated;
SELECT count(*) AS invalid_indexes FROM pg_index i JOIN pg_class c ON i.indexrelid = c.oid
WHERE c.relnamespace = 'public'::regnamespace AND NOT i.indisvalid;
ROLLBACK;
