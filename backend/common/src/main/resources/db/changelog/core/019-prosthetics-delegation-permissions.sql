--liquibase formatted sql

--changeset split-core:21
-- Definitions only: grants stay operator-managed. Pre-inserting grant rows would
-- make role_permissions non-empty and suppress the fresh-install default matrix.
INSERT INTO permissions (code, label, description, category) VALUES
('PROSTHETICS_INSTANCE_DELEGATE',
 'Може робити делегування процесу протезування',
 'Створення заявки на передачу власного відкритого процесу протезування',
 'Протезування'),
('PROSTHETICS_INSTANCE_RECEIVE',
 'Може приймати делегування процесу протезування',
 'Приймання або відхилення заявки на передачу процесу протезування',
 'Протезування'),
('PROSTHETICS_INSTANCE_FORCE_DELEGATE',
 'Може примусово перепризначати процес протезування',
 'Створення заявки на примусову передачу чужого відкритого процесу',
 'Протезування')
ON CONFLICT (code) DO NOTHING;

--rollback DELETE FROM role_permissions WHERE permission_code IN ('PROSTHETICS_INSTANCE_DELEGATE', 'PROSTHETICS_INSTANCE_RECEIVE', 'PROSTHETICS_INSTANCE_FORCE_DELEGATE');
--rollback DELETE FROM permissions WHERE code IN ('PROSTHETICS_INSTANCE_DELEGATE', 'PROSTHETICS_INSTANCE_RECEIVE', 'PROSTHETICS_INSTANCE_FORCE_DELEGATE');