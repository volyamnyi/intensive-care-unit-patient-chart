--liquibase formatted sql

--changeset shift-handover:46
--comment Human-readable department labels; ids remain the only source of scope.
CREATE TABLE handover_departments (
    department_id UUID PRIMARY KEY,
    name VARCHAR(255) NOT NULL CHECK (LENGTH(TRIM(name)) > 0),
    parent_name VARCHAR(255),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_by BIGINT NOT NULL
);
--rollback DROP TABLE handover_departments;