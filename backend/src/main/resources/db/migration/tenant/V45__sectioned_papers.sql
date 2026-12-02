-- Sectioned papers (school style: प्र.१ अ) / ब) …, each section with its own instruction and its own
-- numbering). Flagged at Receiving Manuscript; each section's instruction is stored as a question
-- group of kind SECTION, alongside passages and shared figures.
ALTER TABLE manuscript_processing_transactions
    ADD COLUMN sectioned_paper BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE extracted_question_groups DROP CONSTRAINT IF EXISTS extracted_question_groups_kind_check;
ALTER TABLE extracted_question_groups
    ADD CONSTRAINT extracted_question_groups_kind_check CHECK (kind IN ('PASSAGE', 'FIGURE', 'SECTION'));

ALTER TABLE master_content_question_groups DROP CONSTRAINT IF EXISTS master_content_question_groups_kind_check;
ALTER TABLE master_content_question_groups
    ADD CONSTRAINT master_content_question_groups_kind_check CHECK (kind IN ('PASSAGE', 'FIGURE', 'SECTION'));
