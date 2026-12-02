-- Export to IDML formatting (points). Paper-wide spacing, remembered with the transferred content like the
-- font size; NULL = standard (what the export writes without settings).
ALTER TABLE master_content_batches
    ADD COLUMN idml_space_after_question DOUBLE PRECISION,
    ADD COLUMN idml_space_after_options DOUBLE PRECISION,
    ADD COLUMN idml_space_between_options DOUBLE PRECISION;

-- A question's own font size / spacing, when it differs from the paper's. Kept per manuscript (not per
-- transfer), so a re-transfer keeps them; a NULL value means "as the paper".
CREATE TABLE idml_question_formats (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    transaction_id VARCHAR(255) NOT NULL,
    question_number VARCHAR(50) NOT NULL,
    font_size DOUBLE PRECISION,
    space_after_question DOUBLE PRECISION,
    space_after_options DOUBLE PRECISION,
    updated_by VARCHAR(255),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_idml_question_formats UNIQUE (transaction_id, question_number)
);
CREATE INDEX idx_idml_question_formats_transaction ON idml_question_formats(transaction_id);
