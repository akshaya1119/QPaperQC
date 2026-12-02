CREATE TABLE idml_import_batches (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    transaction_id VARCHAR(255) NOT NULL,
    actual_page_count INT NOT NULL,
    storage_path VARCHAR(500) NOT NULL,
    imported_by VARCHAR(255) NOT NULL,
    imported_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE idml_import_questions (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    batch_id UUID NOT NULL REFERENCES idml_import_batches(id),
    question_number VARCHAR(50) NOT NULL,
    rendered_height_points DOUBLE PRECISION NOT NULL,
    has_real_image BOOLEAN NOT NULL DEFAULT FALSE,
    image_path VARCHAR(500)
);

CREATE INDEX idx_idml_import_batches_transaction_id ON idml_import_batches(transaction_id);
CREATE INDEX idx_idml_import_questions_batch_id ON idml_import_questions(batch_id);
