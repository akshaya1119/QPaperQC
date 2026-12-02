ALTER TABLE manuscript_processing_transactions
    ADD COLUMN language VARCHAR(20) NOT NULL DEFAULT 'ENGLISH',
    ADD COLUMN failure_reason TEXT;

CREATE TABLE extraction_records (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    transaction_id VARCHAR(40) NOT NULL REFERENCES manuscript_processing_transactions(transaction_id),
    file_name VARCHAR(512) NOT NULL,
    language VARCHAR(64) NOT NULL,
    question_count INT NOT NULL,
    created_by VARCHAR(100),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_extraction_records_transaction_id ON extraction_records(transaction_id);

CREATE TABLE extracted_questions (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    extraction_record_id UUID NOT NULL REFERENCES extraction_records(id) ON DELETE CASCADE,
    sequence_index INT NOT NULL,
    question_number VARCHAR(32) NOT NULL,
    language VARCHAR(16),
    question TEXT NOT NULL,
    correct_answer TEXT
);

CREATE INDEX idx_extracted_questions_record_id ON extracted_questions(extraction_record_id);

CREATE TABLE extracted_question_options (
    question_id UUID NOT NULL REFERENCES extracted_questions(id) ON DELETE CASCADE,
    option_index INT NOT NULL,
    option_text TEXT NOT NULL,
    PRIMARY KEY (question_id, option_index)
);
