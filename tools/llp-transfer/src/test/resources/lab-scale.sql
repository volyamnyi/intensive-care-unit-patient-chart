INSERT INTO public.prescription_lists(id, patient_id, status)
SELECT gen_random_uuid(), 20000 + g, 'Saved'
FROM generate_series(1, 405) g;

WITH numbered AS (
    SELECT id, row_number() OVER (ORDER BY id) AS rn
    FROM public.prescription_lists
)
INSERT INTO public.prescription_items(id, list_id, medicine_name, medicine_method, status, medicine_category_id)
SELECT gen_random_uuid(), n.id, 'Scale ' || g, 'Пероральний', 'Active', (g % 10)
FROM generate_series(1, 631) g
JOIN numbered n ON n.rn = 1 + (g % 407);

INSERT INTO public.prescription_item_days(id, item_id, day_date)
SELECT gen_random_uuid(), i.id, DATE '2026-01-01' + d
FROM public.prescription_items i
CROSS JOIN generate_series(0, 20) d
WHERE i.medicine_name LIKE 'Scale %';

INSERT INTO public.prescription_day_parts(id, day_id, period, is_planned, is_completed)
SELECT gen_random_uuid(), d.id, p.period, false, false
FROM public.prescription_item_days d
JOIN public.prescription_items i ON i.id = d.item_id
CROSS JOIN (VALUES ('morning'), ('day'), ('evening'), ('night')) p(period)
WHERE i.medicine_name LIKE 'Scale %';

INSERT INTO public.audit_outbox(audit_id, payload, payload_hash, relay_status, delivered_at)
SELECT gen_random_uuid(), jsonb_build_object('synthetic', g), repeat('a', 64), 'DELIVERED', now()
FROM generate_series(1, 5648) g;
