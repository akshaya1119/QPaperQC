-- Reusable front/back cover page templates and per-manuscript cover designs (JSON payload).
CREATE TABLE cover_page_templates (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name VARCHAR(200) NOT NULL UNIQUE,
    design_json TEXT NOT NULL,
    created_by VARCHAR(150),
    updated_by VARCHAR(150),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE manuscript_cover_designs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    transaction_id VARCHAR(120) NOT NULL UNIQUE,
    template_id UUID REFERENCES cover_page_templates(id) ON DELETE SET NULL,
    include_front_cover BOOLEAN NOT NULL DEFAULT TRUE,
    include_back_cover BOOLEAN NOT NULL DEFAULT TRUE,
    design_json TEXT NOT NULL,
    updated_by VARCHAR(150),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_manuscript_cover_designs_template_id ON manuscript_cover_designs(template_id);
