--liquibase formatted sql

--changeset split-core:17
-- Handover (Передача зміни) permission definitions. Only DEFINITION rows are added here,
-- mirroring core/005: grants are Java-seeded by PermissionService.seedIfEmpty() from
-- PermissionCatalog.defaultMatrix() and only fire when role_permissions is empty.
INSERT INTO permissions (code, label, description, category) VALUES
('MODULE_HANDOVER_ACCESS', 'Модуль: Передача зміни', 'Навігація до модуля передачі зміни', 'Модулі'),
('HANDOVER_VIEW', 'Перегляд передачі зміни', 'Перегляд передач і клінічного змісту модуля', 'Передача зміни'),
('HANDOVER_CREATE', 'Створення передачі', 'Створення та редагування передачі зміни', 'Передача зміни'),
('HANDOVER_SUBMIT_ACCEPT', 'Здача та прийняття', 'Здача та прийняття передачі зміни', 'Передача зміни'),
('HANDOVER_DEPARTMENT_REGISTER', 'Реєстрація відділення', 'Реєстрація відділення з MIS-id у модулі передачі', 'Передача зміни'),
('HANDOVER_DEPARTMENT_RENAME', 'Перейменування відділення', 'Зміна назви та MIS-id відділення', 'Передача зміни'),
('HANDOVER_MEMBER_MANAGE', 'Призначення лікарів', 'Призначення та відкликання лікарів у відділенні передачі', 'Передача зміни'),
('HANDOVER_HUDDLE_REPORT', 'Нарада (звіт медсестри)', 'Внесення показників наради медсестрою', 'Передача зміни')
ON CONFLICT (code) DO NOTHING;

--rollback DELETE FROM permissions WHERE code IN ('MODULE_HANDOVER_ACCESS','HANDOVER_VIEW','HANDOVER_CREATE','HANDOVER_SUBMIT_ACCEPT','HANDOVER_DEPARTMENT_REGISTER','HANDOVER_DEPARTMENT_RENAME','HANDOVER_MEMBER_MANAGE','HANDOVER_HUDDLE_REPORT');