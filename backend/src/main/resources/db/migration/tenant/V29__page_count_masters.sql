CREATE TABLE page_count_masters (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    number_of_questions INT NOT NULL,
    paper_type VARCHAR(20) NOT NULL CHECK (paper_type IN ('SINGLE', 'BILINGUAL')),
    expected_pages INT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_page_count_masters_key UNIQUE (number_of_questions, paper_type)
);
