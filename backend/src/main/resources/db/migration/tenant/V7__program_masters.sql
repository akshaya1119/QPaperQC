CREATE TABLE program_masters (
    program_id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    program_code VARCHAR(50) NOT NULL UNIQUE,
    program_name VARCHAR(200) NOT NULL,
    group_id UUID NOT NULL REFERENCES group_masters(group_id),
    session_id UUID NOT NULL REFERENCES session_masters(session_id),
    exam_type_id UUID NOT NULL REFERENCES exam_type_masters(exam_type_id),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
