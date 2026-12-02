CREATE TABLE jumbling_master_keys (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    transaction_id VARCHAR(255) NOT NULL,
    uploaded_by VARCHAR(255) NOT NULL,
    uploaded_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE jumbling_master_key_entries (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    master_key_id UUID NOT NULL REFERENCES jumbling_master_keys(id),
    question_number VARCHAR(50) NOT NULL,
    correct_answer VARCHAR(10) NOT NULL
);

CREATE TABLE jumbling_key_export_batches (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    run_id UUID NOT NULL REFERENCES jumbling_runs(id),
    master_key_id UUID NOT NULL REFERENCES jumbling_master_keys(id),
    destination_subfolder VARCHAR(255),
    generated_by VARCHAR(255) NOT NULL,
    generated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE jumbling_key_export_copies (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    batch_id UUID NOT NULL REFERENCES jumbling_key_export_batches(id),
    copy_index INT NOT NULL,
    filename VARCHAR(255) NOT NULL,
    storage_path VARCHAR(500),
    success BOOLEAN NOT NULL,
    error_message VARCHAR(1000)
);

CREATE INDEX idx_jumbling_master_keys_transaction_id ON jumbling_master_keys(transaction_id);
CREATE INDEX idx_jumbling_master_key_entries_master_key_id ON jumbling_master_key_entries(master_key_id);
CREATE INDEX idx_jumbling_key_export_batches_run_id ON jumbling_key_export_batches(run_id);
CREATE INDEX idx_jumbling_key_export_copies_batch_id ON jumbling_key_export_copies(batch_id);
