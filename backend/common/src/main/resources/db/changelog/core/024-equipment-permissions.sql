--liquibase formatted sql
--changeset supercare:equipment-permissions
INSERT INTO permissions (code,label,description,category) VALUES
('EQUIPMENT_CHECK','Перевірка обладнання','Заповнення чек-листа','Обладнання'),
('EQUIPMENT_HISTORY','Журнал обладнання','Перегляд перевірок напряму','Обладнання');
