CREATE TABLE jumbling_runs (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    transaction_id VARCHAR(255) NOT NULL,
    logic_type VARCHAR(50) NOT NULL,
    position_sequence VARCHAR(100) NOT NULL,
    copy_count INT NOT NULL,
    generated_by VARCHAR(255) NOT NULL,
    generated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE jumbling_run_copies (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    run_id UUID NOT NULL REFERENCES jumbling_runs(id),
    copy_index INT NOT NULL
);

CREATE TABLE jumbling_run_copy_pages (
    copy_id UUID NOT NULL REFERENCES jumbling_run_copies(id),
    position_index INT NOT NULL,
    original_content_page_number INT NOT NULL,
    PRIMARY KEY (copy_id, position_index)
);

CREATE TABLE jumbling_run_copy_questions (
    copy_id UUID NOT NULL REFERENCES jumbling_run_copies(id),
    position_index INT NOT NULL,
    original_question_number VARCHAR(50) NOT NULL,
    PRIMARY KEY (copy_id, position_index)
);

CREATE INDEX idx_jumbling_runs_transaction_id ON jumbling_runs(transaction_id);
CREATE INDEX idx_jumbling_run_copies_run_id ON jumbling_run_copies(run_id);
