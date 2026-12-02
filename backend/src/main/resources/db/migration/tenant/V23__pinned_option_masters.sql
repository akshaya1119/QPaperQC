-- Catalog of option phrases ("All of the above", "None of these", etc.) that must stay pinned to
-- a fixed position within a question's options, per language — feeds the future "All of the Above
-- should only be the last option"-style Error Rule. CHECK constraints list only what's supported
-- today (position: LAST; language: the single-language Paper Language options, excluding
-- BILINGUAL) — widen both via a new migration if more values are added later.
CREATE TABLE pinned_option_masters (
    pinned_option_id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    option_text VARCHAR(500) NOT NULL,
    position VARCHAR(20) NOT NULL CHECK (position IN ('LAST')),
    language VARCHAR(20) NOT NULL CHECK (language IN ('ENGLISH', 'HINDI', 'MARATHI', 'GUJARATI')),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
