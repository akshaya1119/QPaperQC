CREATE TABLE group_masters (
    group_id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    group_name VARCHAR(200) NOT NULL,
    group_code VARCHAR(50) NOT NULL UNIQUE,
    contact VARCHAR(50),
    address TEXT,
    logo_path VARCHAR(500),
    logo_content_type VARCHAR(100),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
