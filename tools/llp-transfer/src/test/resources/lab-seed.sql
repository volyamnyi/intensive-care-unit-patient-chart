TRUNCATE public.prescription_lists, public.prescription_items, public.prescription_item_days,
    public.prescription_day_parts, public.prescription_executions, public.prescription_signatures,
    public.vital_sign_lists, public.vital_sign_days, public.vital_sign_entries,
    public.drug_interaction_drugs, public.drug_interaction_pairs, public.audit_outbox;

INSERT INTO public.prescription_lists
    (id, patient_id, hospitalization_id, department_id, document_name, status,
     editing_user_id, editing_started_at, created_at, created_by, updated_at, updated_by,
     version, is_deleted)
VALUES
    ('11111111-1111-1111-1111-111111111111', 1001,
     'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 19, 'Листок № 1', 'Saved',
     'bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb', TIMESTAMP '2026-03-29 03:30:00.123456',
     TIMESTAMP '2026-03-01 08:00:00.000001', 42,
     TIMESTAMP '2026-03-29 03:30:00.654321', 43, 3, NULL),
    ('22222222-2222-2222-2222-222222222222', 1002, NULL, NULL, '', 'Finished',
     NULL, NULL, TIMESTAMP '2026-01-01 00:00:00', 0,
     TIMESTAMP '2026-01-01 00:00:00', 0, 0, false);

INSERT INTO public.prescription_items
    (id, list_id, medicine_name, medicine_method, regime, status, sort_order,
     created_at, created_by, updated_at, updated_by, version, is_deleted,
     medicine_atc_code, medicine_category_id, medicine_package_name)
VALUES
    ('33333333-3333-3333-3333-333333333333', '11111111-1111-1111-1111-111111111111',
     'Амоксиклавін 250 mg 🩺', 'Внутрішньовенний', '   ', 'Active', NULL,
     TIMESTAMP '2026-03-01 08:00:00.000002', 42,
     TIMESTAMP '2026-03-02 09:00:00.000003', 43, 7, NULL,
     'J01CR02', 7, 'Пакет'),
    ('44444444-4444-4444-4444-444444444444', '22222222-2222-2222-2222-222222222222',
     'Парацетамол', 'Пероральний', NULL, NULL, 0,
     TIMESTAMP '2026-01-02 00:00:00', 0, TIMESTAMP '2026-01-02 00:00:00', 0, 0, false,
     NULL, NULL, NULL);

INSERT INTO public.prescription_item_days
    (id, item_id, day_date, created_at, created_by, updated_at, updated_by, version, is_deleted)
VALUES
    ('55555555-5555-5555-5555-555555555555', '33333333-3333-3333-3333-333333333333',
     DATE '2026-03-29', TIMESTAMP '2026-03-01 08:00:00', 42,
     TIMESTAMP '2026-03-01 08:00:00', 42, 0, false),
    ('66666666-6666-6666-6666-666666666666', '33333333-3333-3333-3333-333333333333',
     DATE '2026-03-30', TIMESTAMP '2026-03-01 08:00:00', 42,
     TIMESTAMP '2026-03-01 08:00:00', 42, 0, true),
    ('77777777-7777-7777-7777-777777777777', '44444444-4444-4444-4444-444444444444',
     DATE '2026-01-02', TIMESTAMP '2026-01-02 00:00:00', 0,
     TIMESTAMP '2026-01-02 00:00:00', 0, 0, NULL);

INSERT INTO public.prescription_day_parts
    (id, day_id, period, dose, is_planned, is_planned_finished, is_completed,
     is_completed_finished, doctor_name, nurse_name, created_at, created_by, updated_at,
     updated_by, version, is_deleted)
VALUES
    ('88888888-8888-8888-8888-888888888881', '55555555-5555-5555-5555-555555555555',
     'morning', '500 мг', true, true, true, true, 'Лікар', 'Сестра',
     TIMESTAMP '2026-03-01 08:00:00.100000', 42, TIMESTAMP '2026-03-29 03:30:00.200000', 43,
     2, false),
    ('88888888-8888-8888-8888-888888888882', '55555555-5555-5555-5555-555555555555',
     'day', NULL, NULL, NULL, false, NULL, NULL, '   ',
     TIMESTAMP '2026-03-01 08:00:00', 42, TIMESTAMP '2026-03-01 08:00:00', 42, 0, NULL),
    ('88888888-8888-8888-8888-888888888883', '55555555-5555-5555-5555-555555555555',
     'evening', '1 таб', false, false, false, false, NULL, NULL,
     TIMESTAMP '2026-03-01 08:00:00', 42, TIMESTAMP '2026-03-01 08:00:00', 42, 0, false),
    ('88888888-8888-8888-8888-888888888884', '55555555-5555-5555-5555-555555555555',
     'night', '1 таб', false, false, false, false, NULL, NULL,
     TIMESTAMP '2026-03-01 08:00:00', 42, TIMESTAMP '2026-03-01 08:00:00', 42, 0, true),
    ('99999999-9999-9999-9999-999999999991', '77777777-7777-7777-7777-777777777777',
     'night', '2 таб', false, false, false, false, NULL, NULL,
     TIMESTAMP '2026-01-02 00:00:00', 0, TIMESTAMP '2026-01-02 00:00:00', 0, 0, false);

INSERT INTO public.prescription_executions
    (id, day_part_id, executed_by, executed_at, actual_dose, status, requires_2p_auth,
     second_person_id, comment, created_at, created_by, updated_at, updated_by, version,
     is_deleted, administered_at, dispensed_at, administered_at_manual)
VALUES
    ('aaaaaaaa-1111-1111-1111-111111111111', '88888888-8888-8888-8888-888888888881',
     'bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb', TIMESTAMP '2026-03-29 03:30:00.111111',
     '500 мг', 'COMPLETED', true, 'cccccccc-cccc-cccc-cccc-cccccccccccc',
     'Коментар з пробілами   ', TIMESTAMP '2026-03-29 03:30:00.222222', 43,
     TIMESTAMP '2026-03-29 03:30:00.333333', 43, 1, false,
     TIMESTAMP '2026-03-29 03:30:00.123456', TIMESTAMP '2026-03-29 03:15:11.654321', true),
    ('aaaaaaaa-2222-2222-2222-222222222222', '88888888-8888-8888-8888-888888888882',
     NULL, NULL, NULL, NULL, NULL, NULL, NULL,
     TIMESTAMP '2026-03-01 08:00:00', 42, TIMESTAMP '2026-03-01 08:00:00', 42, 0, NULL,
     NULL, NULL, false),
    ('aaaaaaaa-3333-3333-3333-333333333333', '99999999-9999-9999-9999-999999999991',
     NULL, NULL, NULL, NULL, NULL, NULL, NULL,
     TIMESTAMP '2026-01-02 00:00:00', 0, TIMESTAMP '2026-01-02 00:00:00', 0, 0, true,
     NULL, NULL, false);

INSERT INTO public.prescription_signatures
    (id, item_id, user_id, role, signed_at, hash, status, created_at, created_by,
     updated_at, updated_by, version, is_deleted)
VALUES
    ('dddddddd-1111-1111-1111-111111111111', '33333333-3333-3333-3333-333333333333',
     'eeeeeeee-eeee-eeee-eeee-eeeeeeeeeeee', 'DOCTOR',
     TIMESTAMP '2026-03-29 03:30:00.123456', 'hash-value', 'ACTIVE',
     TIMESTAMP '2026-03-29 03:30:00', 42, TIMESTAMP '2026-03-29 03:30:00', 42, 0, false),
    ('dddddddd-2222-2222-2222-222222222222', NULL,
     'eeeeeeee-eeee-eeee-eeee-eeeeeeeeeeee', 'NURSE',
     TIMESTAMP '2026-03-30 04:00:00', NULL, NULL,
     TIMESTAMP '2026-03-30 04:00:00', 0, TIMESTAMP '2026-03-30 04:00:00', 0, 0, NULL);

INSERT INTO public.vital_sign_lists
    (id, prescription_list_id, created_at, created_by, updated_at, updated_by, version, is_deleted)
VALUES
    ('ffffffff-1111-1111-1111-111111111111', '11111111-1111-1111-1111-111111111111',
     TIMESTAMP '2026-03-01 08:00:00', 42, TIMESTAMP '2026-03-01 08:00:00', 42, 0, false);

INSERT INTO public.vital_sign_days
    (id, vital_list_id, day_date, created_at, created_by, updated_at, updated_by, version, is_deleted)
VALUES
    ('ffffffff-2222-2222-2222-222222222222', 'ffffffff-1111-1111-1111-111111111111',
     DATE '2026-03-29', TIMESTAMP '2026-03-01 08:00:00', 42,
     TIMESTAMP '2026-03-01 08:00:00', 42, 0, false);

INSERT INTO public.vital_sign_entries
    (id, day_id, period, temperature, systolic_bp, diastolic_bp, spo2, pulse, stool,
     pain_score, created_at, created_by, updated_at, updated_by, version, is_deleted)
VALUES
    ('ffffffff-3333-3333-3333-333333333331', 'ffffffff-2222-2222-2222-222222222222',
     'morning', 36.7, 120, 80, 98, 72, 'нормальний   ', 0,
     TIMESTAMP '2026-03-29 08:00:00', 42, TIMESTAMP '2026-03-29 08:00:00', 42, 0, false),
    ('ffffffff-3333-3333-3333-333333333332', 'ffffffff-2222-2222-2222-222222222222',
     'night', NULL, NULL, NULL, NULL, NULL, '', NULL,
     TIMESTAMP '2026-03-29 20:00:00', 42, TIMESTAMP '2026-03-29 20:00:00', 42, 0, NULL);

INSERT INTO public.drug_interaction_drugs
    (id, atc_code, source_id, generic_en, ukrainian_raw, confidence,
     created_at, created_by, updated_at, updated_by, version, is_deleted)
VALUES
    ('abababab-1111-1111-1111-111111111111', 'A01AA01', 'src-1', 'Alpha',
     'Альфа', 0.985, TIMESTAMP '2026-03-01 08:00:00', 0,
     TIMESTAMP '2026-03-01 08:00:00', 0, 0, NULL),
    ('abababab-2222-2222-2222-222222222222', 'B01AB02', NULL, NULL,
     'Бета', NULL, TIMESTAMP '2026-03-01 08:00:00', 0,
     TIMESTAMP '2026-03-01 08:00:00', 0, 0, false);

INSERT INTO public.drug_interaction_pairs
    (id, drug_a_atc, drug_b_atc, severity, interaction, interaction_id,
     interaction_confidence, row_hash, created_at, created_by, updated_at, updated_by,
     version, is_deleted)
VALUES
    ('acacacac-1111-1111-1111-111111111111', 'A01AA01', 'B01AB02', 'medium',
     'Тестова взаємодія 🧪', 'int-1', 0.500, repeat('a', 64),
     TIMESTAMP '2026-03-01 08:00:00', 0, TIMESTAMP '2026-03-01 08:00:00', 0, 0, false);

INSERT INTO public.audit_outbox
    (audit_id, payload, payload_hash, created_at, relay_status, relay_attempts,
     next_attempt_at, lease_until, delivered_at, last_error_code)
VALUES
    ('a0000000-0000-0000-0000-000000000001', '{"auditId":"a0000000-0000-0000-0000-000000000001","z":1,"a":{"b":2}}',
     repeat('b', 64), TIMESTAMP WITH TIME ZONE '2026-03-29 03:30:00.123456+00',
     'PENDING', 0, TIMESTAMP WITH TIME ZONE '2026-03-29 03:30:00+00', NULL, NULL, NULL),
    ('a0000000-0000-0000-0000-000000000002', '{"auditId":"a0000000-0000-0000-0000-000000000002"}',
     repeat('c', 64), TIMESTAMP WITH TIME ZONE '2026-03-29 04:00:00+03',
     'PROCESSING', 2, TIMESTAMP WITH TIME ZONE '2026-03-29 00:59:59+00',
     TIMESTAMP WITH TIME ZONE '2026-03-29 01:00:00.000001+00', NULL, 'RETRY'),
    ('a0000000-0000-0000-0000-000000000003', '{"auditId":"a0000000-0000-0000-0000-000000000003"}',
     repeat('d', 64), TIMESTAMP WITH TIME ZONE '2026-03-29 05:00:00+00',
     'DELIVERED', 1, TIMESTAMP WITH TIME ZONE '2026-03-29 05:00:00+00', NULL,
     TIMESTAMP WITH TIME ZONE '2026-03-29 05:00:01.123456+00', NULL),
    ('a0000000-0000-0000-0000-000000000004', '{"auditId":"a0000000-0000-0000-0000-000000000004"}',
     repeat('e', 64), TIMESTAMP WITH TIME ZONE '2026-03-29 06:00:00+00',
     'DEAD', 5, TIMESTAMP WITH TIME ZONE '2026-03-29 06:00:00+00', NULL, NULL, 'DEAD_LETTER');
