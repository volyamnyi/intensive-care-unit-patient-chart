--liquibase formatted sql

--changeset split-prosth:40
--comment Activate TP-UL-02 (c0000004) after full end-to-end acceptance (#466).
--comment Forward-only: flips DRAFT -> ACTIVE. Rollback restores DRAFT.
UPDATE prosthetics_flow_templates
   SET status = 'ACTIVE',
       updated_at = NOW(),
       updated_by = 0
 WHERE id = 'c0000004-0000-0000-0000-000000000004'
   AND status = 'DRAFT';

--rollback UPDATE prosthetics_flow_templates
--rollback    SET status = 'DRAFT',
--rollback        updated_at = NOW(),
--rollback        updated_by = 0
--rollback  WHERE id = 'c0000004-0000-0000-0000-000000000004'
--rollback    AND status = 'ACTIVE';