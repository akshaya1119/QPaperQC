-- Question groups: consecutive questions that share one PASSAGE (printed before them, e.g. a poem
-- followed by Q41–44) or one shared FIGURE (printed after the first of them, e.g. "Study the figure
-- and answer Q10–12"). group_number (G1, G2, … in order of appearance) is shared by a bilingual
-- paper's two languages; there is one group row per language. A question belongs to a group via
-- its own group_number (null = standalone). Groups must never be split or separated by jumbling.
CREATE TABLE extracted_question_groups (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    extraction_record_id UUID NOT NULL REFERENCES extraction_records(id) ON DELETE CASCADE,
    group_number INT NOT NULL,
    language VARCHAR(20),
    kind VARCHAR(20) NOT NULL CHECK (kind IN ('PASSAGE', 'FIGURE')),
    heading TEXT,
    passage_text TEXT,
    page_number INT,
    image_path VARCHAR(500)
);

CREATE INDEX idx_extracted_question_groups_record ON extracted_question_groups(extraction_record_id);

ALTER TABLE extracted_questions ADD COLUMN group_number INT;

-- Carried forward unchanged by the Master Content transfer, so typesetting and jumbling see groups.
CREATE TABLE master_content_question_groups (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    batch_id UUID NOT NULL REFERENCES master_content_batches(id) ON DELETE CASCADE,
    group_number INT NOT NULL,
    language VARCHAR(20),
    kind VARCHAR(20) NOT NULL CHECK (kind IN ('PASSAGE', 'FIGURE')),
    heading TEXT,
    passage_text TEXT,
    page_number INT,
    image_path VARCHAR(500)
);

CREATE INDEX idx_master_content_question_groups_batch ON master_content_question_groups(batch_id);

ALTER TABLE master_content_questions ADD COLUMN group_number INT;
