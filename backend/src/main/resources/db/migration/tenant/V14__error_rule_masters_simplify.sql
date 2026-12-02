-- Simplified per direction: Error Rule Master keeps only name + description. rule_type,
-- rule_parameters, and active are dropped for now — existing rows (name only) are preserved.
ALTER TABLE error_rule_masters
    DROP COLUMN rule_type,
    DROP COLUMN rule_parameters,
    DROP COLUMN active,
    ADD COLUMN description TEXT;
