-- Catalog of QC error-checking rules (design spec §2.4). rule_type is intentionally a free string,
-- not a DB-level enum, so new rule types can be added later purely by writing a new processor,
-- one rule at a time.
CREATE TABLE error_rule_masters (
    rule_id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    rule_name VARCHAR(200) NOT NULL,
    rule_type VARCHAR(50) NOT NULL,
    rule_parameters JSONB,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
