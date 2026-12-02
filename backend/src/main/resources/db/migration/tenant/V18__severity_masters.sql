-- Severity Master: Administrator-managed classification (Name + Rank), same mutable-row +
-- transaction_logs pattern as every other master. Rank is a plain integer, ascending with
-- severity, so the Error QC screen can sort/group by actual severity rather than alphabetically.
CREATE TABLE severity_masters (
    severity_id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    severity_name VARCHAR(100) NOT NULL,
    rank INT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO severity_masters (severity_name, rank, updated_at) VALUES
    ('Low', 1, CURRENT_TIMESTAMP),
    ('Medium', 2, CURRENT_TIMESTAMP),
    ('High', 3, CURRENT_TIMESTAMP),
    ('Critical', 4, CURRENT_TIMESTAMP);

-- Error Rule Master gains a Severity reference — every violation of a rule inherits its severity
-- from here, rather than each QcRuleProcessor deciding severity per violation.
ALTER TABLE error_rule_masters
    ADD COLUMN severity_id UUID REFERENCES severity_masters(severity_id);
