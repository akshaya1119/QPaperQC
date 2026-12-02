ALTER TABLE jumbling_runs ADD COLUMN accepted_by VARCHAR(255);
ALTER TABLE jumbling_runs ADD COLUMN accepted_at TIMESTAMP WITH TIME ZONE;

CREATE TABLE jumbling_export_batches (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    run_id UUID NOT NULL REFERENCES jumbling_runs(id),
    destination_subfolder VARCHAR(255),
    exported_by VARCHAR(255) NOT NULL,
    exported_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE jumbling_export_copies (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    batch_id UUID NOT NULL REFERENCES jumbling_export_batches(id),
    copy_index INT NOT NULL,
    filename VARCHAR(255) NOT NULL,
    series VARCHAR(255),
    header VARCHAR(255),
    footer VARCHAR(255),
    storage_path VARCHAR(500),
    success BOOLEAN NOT NULL,
    error_message VARCHAR(1000)
);

CREATE INDEX idx_jumbling_export_batches_run_id ON jumbling_export_batches(run_id);
CREATE INDEX idx_jumbling_export_copies_batch_id ON jumbling_export_copies(batch_id);
