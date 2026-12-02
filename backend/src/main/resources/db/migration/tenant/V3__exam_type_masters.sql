CREATE TABLE exam_type_masters (
    exam_type_id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    exam_type_name VARCHAR(200) NOT NULL UNIQUE,
    duration_minutes INTEGER NOT NULL,
    marking_scheme VARCHAR(500) NOT NULL,
    negative_marking CHAR(1) NOT NULL CHECK (negative_marking IN ('Y', 'N')),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
