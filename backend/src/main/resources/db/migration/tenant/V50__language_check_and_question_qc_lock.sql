-- The language a question's script points to when it disagrees with the label the AI gave (e.g.
-- labelled English but written in Devanagari). Never applied automatically: Paper QC asks a person
-- to change or keep the label, then clears it. Null = nothing to ask.
ALTER TABLE extracted_questions
    ADD COLUMN script_language VARCHAR(20);

-- When a question's text was last changed in Question QC — the questions offered for a re-check
-- when Question QC is marked done. Cleared by the error check that re-checks them.
ALTER TABLE extracted_questions
    ADD COLUMN question_qc_edited_at TIMESTAMP WITH TIME ZONE;

-- The first Question QC change (an error reviewed or a question edited). Paper QC is read-only from
-- then on, unless an Administrator unlocks it, which clears this and needs a full error check again.
ALTER TABLE manuscript_processing_transactions
    ADD COLUMN question_qc_started_at TIMESTAMP WITH TIME ZONE;
