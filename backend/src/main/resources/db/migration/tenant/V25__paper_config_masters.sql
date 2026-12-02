-- Field1/Field2 are deliberately generic — the user's own words: "We will give specific names to
-- these fields later on." Kept as plain nullable text until then.
CREATE TABLE paper_config_masters (
    paper_config_id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    code VARCHAR(50) NOT NULL UNIQUE,
    config_name VARCHAR(200) NOT NULL,
    number_of_questions INT NOT NULL,
    number_of_options INT NOT NULL,
    paper_type VARCHAR(20) NOT NULL CHECK (paper_type IN ('SINGLE', 'BILINGUAL')),
    field1 VARCHAR(500),
    field2 VARCHAR(500),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
