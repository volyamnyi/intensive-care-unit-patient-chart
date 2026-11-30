--liquibase formatted sql

--changeset split-core:18
--comment Forward fix: single handover department permission replaces the two codes from 017
INSERT INTO permissions (code, label, description, category) VALUES
('HANDOVER_DEPARTMENT_MANAGE', 'Керування відділенням', 'Реєстрація та перейменування відділення з MIS-id у модулі передачі', 'Передача зміни')
ON CONFLICT (code) DO NOTHING;
--rollback DELETE FROM role_permissions WHERE permission_code = 'HANDOVER_DEPARTMENT_MANAGE';
--rollback DELETE FROM permissions WHERE code = 'HANDOVER_DEPARTMENT_MANAGE';

--changeset split-core:19
--comment Retire grants of the superseded handover department permission codes
DELETE FROM role_permissions WHERE permission_code IN ('HANDOVER_DEPARTMENT_REGISTER','HANDOVER_DEPARTMENT_RENAME');
--rollback SELECT 1;

--changeset split-core:20
--comment Retire the superseded handover department permission definitions
DELETE FROM permissions WHERE code IN ('HANDOVER_DEPARTMENT_REGISTER','HANDOVER_DEPARTMENT_RENAME');
--rollback INSERT INTO permissions (code, label, description, category) VALUES
--rollback ('HANDOVER_DEPARTMENT_REGISTER', 'Реєстрація відділення', 'Реєстрація відділення з MIS-id у модулі передачі', 'Передача зміни'),
--rollback ('HANDOVER_DEPARTMENT_RENAME', 'Перейменування відділення', 'Зміна назви та MIS-id відділення', 'Передача зміни')
--rollback ON CONFLICT (code) DO NOTHING;
