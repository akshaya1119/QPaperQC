CREATE TABLE master_content_batches (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    transaction_id VARCHAR(50) NOT NULL,
    program_id UUID NOT NULL,
    paper_config_id UUID NOT NULL REFERENCES paper_config_masters(paper_config_id),
    transferred_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    transferred_by VARCHAR(100) NOT NULL
);

CREATE INDEX idx_master_content_batches_transaction_id ON master_content_batches(transaction_id);

CREATE TABLE master_content_questions (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    batch_id UUID NOT NULL REFERENCES master_content_batches(id) ON DELETE CASCADE,
    source_question_id UUID NOT NULL,
    sequence_index INT NOT NULL,
    question_number VARCHAR(50) NOT NULL,
    language VARCHAR(20),
    question TEXT NOT NULL,
    correct_answer VARCHAR(500),
    page_number INT,
    image_path VARCHAR(500),
    qc_applied BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX idx_master_content_questions_batch_id ON master_content_questions(batch_id);

CREATE TABLE master_content_question_options (
    question_id UUID NOT NULL REFERENCES master_content_questions(id) ON DELETE CASCADE,
    option_index INT NOT NULL,
    option_text TEXT,
    PRIMARY KEY (question_id, option_index)
);

CREATE TABLE master_content_question_option_labels (
    question_id UUID NOT NULL REFERENCES master_content_questions(id) ON DELETE CASCADE,
    option_index INT NOT NULL,
    option_label VARCHAR(20),
    PRIMARY KEY (question_id, option_index)
);
