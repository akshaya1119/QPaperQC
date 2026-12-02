ALTER TABLE error_rule_masters ADD COLUMN display_order INT;

WITH ordered AS (
    SELECT rule_id, ROW_NUMBER() OVER (ORDER BY rule_name COLLATE "C" ASC) AS rn
    FROM error_rule_masters
)
UPDATE error_rule_masters e
SET display_order = ordered.rn
FROM ordered
WHERE e.rule_id = ordered.rule_id;

ALTER TABLE error_rule_masters ALTER COLUMN display_order SET NOT NULL;
ALTER TABLE error_rule_masters ADD CONSTRAINT uq_error_rule_masters_display_order UNIQUE (display_order);
