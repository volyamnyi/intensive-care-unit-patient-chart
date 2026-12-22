--liquibase formatted sql

--changeset split-prosth:49
-- 041 assigned index 2 to both steps. Keep each step's PPE and checks attached.
UPDATE prosthetics_template_steps
SET order_index = CASE id
        WHEN 'e0000113-0000-0000-0000-000000000113' THEN 2
        WHEN 'e0000123-0000-0000-0000-000000000123' THEN 3
    END,
    updated_at = NOW()
WHERE stage_id = 'd0000045-0000-0000-0000-000000000045'
  AND id IN ('e0000113-0000-0000-0000-000000000113', 'e0000123-0000-0000-0000-000000000123');

--rollback UPDATE prosthetics_template_steps SET order_index = 2, updated_at = NOW() WHERE stage_id = 'd0000045-0000-0000-0000-000000000045' AND id = 'e0000123-0000-0000-0000-000000000123';
