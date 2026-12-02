--liquibase formatted sql

--changeset split-core:22
--comment Retire handover department/member administration permissions removed from the product.
DELETE FROM role_permissions WHERE permission_code IN ('HANDOVER_DEPARTMENT_MANAGE', 'HANDOVER_MEMBER_MANAGE');
DELETE FROM permissions WHERE code IN ('HANDOVER_DEPARTMENT_MANAGE', 'HANDOVER_MEMBER_MANAGE');
--rollback INSERT INTO permissions (code, label, description, category) VALUES
--rollback ('HANDOVER_DEPARTMENT_MANAGE', 'Керування відділенням', 'Реєстрація та перейменування відділення з MIS-id у модулі передачі', 'Передача зміни'),
--rollback ('HANDOVER_MEMBER_MANAGE', 'Призначення лікарів', 'Призначення та відкликання лікарів у відділенні передачі', 'Передача зміни')
--rollback ON CONFLICT (code) DO NOTHING;
--rollback INSERT INTO role_permissions (role, permission_code) VALUES
--rollback ('HEAD_OF_DEPARTMENT', 'HANDOVER_DEPARTMENT_MANAGE'),
--rollback ('HEAD_OF_DEPARTMENT', 'HANDOVER_MEMBER_MANAGE'),
--rollback ('ADMINISTRATOR', 'HANDOVER_DEPARTMENT_MANAGE'),
--rollback ('ADMINISTRATOR', 'HANDOVER_MEMBER_MANAGE')
--rollback ON CONFLICT DO NOTHING;