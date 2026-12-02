CREATE TABLE manuscript_processing_transactions (
    transaction_id VARCHAR(40) PRIMARY KEY,
    program_id UUID NOT NULL REFERENCES program_masters(program_id),
    subject VARCHAR(200) NOT NULL,
    code VARCHAR(100) NOT NULL,
    processing_date DATE NOT NULL,
    field1 VARCHAR(500),
    field2 VARCHAR(500),
    field3 VARCHAR(500),
    field4 VARCHAR(500),
    field5 VARCHAR(500),
    file_path VARCHAR(500) NOT NULL,
    file_content_type VARCHAR(100) NOT NULL,
    original_file_name VARCHAR(300) NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'UPLOADED',
    uploaded_by VARCHAR(100) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
