-- Error Processing screen (Error Rule Master plan, piece 2+3): persists one row per
-- "Run Error Check" click (append-only, never overwritten — mirrors extraction_records'
-- getLatestExtractionRecord() pattern), which rule selections were part of that run, and
-- any errors a rule's processor detected.
CREATE TABLE manuscript_qc_runs (
    run_id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    transaction_id VARCHAR(40) NOT NULL REFERENCES manuscript_processing_transactions(transaction_id),
    executed_by VARCHAR(100) NOT NULL,
    executed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_manuscript_qc_runs_transaction_id ON manuscript_qc_runs(transaction_id);

-- Records every rule the operator selected for a run, and whether a processor was actually
-- registered under that rule's exact name at run time (rule_id is not FK-constrained on delete
-- since error_rule_masters allows hard deletes and this table is a historical record).
CREATE TABLE manuscript_qc_run_rules (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    run_id UUID NOT NULL REFERENCES manuscript_qc_runs(run_id),
    rule_id UUID NOT NULL,
    rule_name VARCHAR(200) NOT NULL,
    processed BOOLEAN NOT NULL
);

CREATE INDEX idx_manuscript_qc_run_rules_run_id ON manuscript_qc_run_rules(run_id);

CREATE TABLE manuscript_qc_errors (
    error_id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    run_id UUID NOT NULL REFERENCES manuscript_qc_runs(run_id),
    transaction_id VARCHAR(40) NOT NULL,
    rule_id UUID NOT NULL,
    rule_name VARCHAR(200) NOT NULL,
    question_number VARCHAR(32),
    detected_text TEXT,
    suggested_correction TEXT,
    description TEXT,
    status VARCHAR(20) NOT NULL DEFAULT 'OPEN',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_manuscript_qc_errors_run_id ON manuscript_qc_errors(run_id);
CREATE INDEX idx_manuscript_qc_errors_transaction_id ON manuscript_qc_errors(transaction_id);
