--liquibase formatted sql

--changeset split-core:23
--comment Retire handover creation and nurse-huddle permissions removed from the product.
DELETE FROM role_permissions WHERE permission_code IN ('HANDOVER_CREATE', 'HANDOVER_HUDDLE_REPORT');
DELETE FROM permissions WHERE code IN ('HANDOVER_CREATE', 'HANDOVER_HUDDLE_REPORT');
--rollback INSERT INTO permissions (code, label, description, category) VALUES
--rollback ('HANDOVER_CREATE', 'Створення передачі', 'Створення та редагування передачі зміни', 'Передача зміни'),
--rollback ('HANDOVER_HUDDLE_REPORT', 'Нарада (звіт медсестри)', 'Внесення показників наради медсестрою', 'Передача зміни')
--rollback ON CONFLICT (code) DO NOTHING;
--rollback INSERT INTO role_permissions (role, permission_code) VALUES
--rollback ('DOCTOR', 'HANDOVER_CREATE'),
--rollback ('HEAD_OF_DEPARTMENT', 'HANDOVER_CREATE'),
--rollback ('ADMINISTRATOR', 'HANDOVER_CREATE'),
--rollback ('NURSE', 'HANDOVER_HUDDLE_REPORT'),
--rollback ('ADMINISTRATOR', 'HANDOVER_HUDDLE_REPORT')
--rollback ON CONFLICT DO NOTHING;