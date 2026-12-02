-- Structured fields for QC errors, so a violation carries enough to be located, categorized, and
-- eventually corrected without parsing its free-text description back apart. question_id is what
-- actually makes a duplicate-serial-number error addressable at all — question_number (text) isn't
-- unique when the manuscript's problem IS a duplicate.
ALTER TABLE manuscript_qc_errors
    ADD COLUMN question_id UUID REFERENCES extracted_questions(id),
    ADD COLUMN related_question_id UUID REFERENCES extracted_questions(id),
    ADD COLUMN language VARCHAR(20),
    ADD COLUMN category VARCHAR(30) NOT NULL DEFAULT 'STRUCTURE',
    ADD COLUMN severity VARCHAR(20) NOT NULL DEFAULT 'CRITICAL',
    ADD COLUMN expected_value TEXT,
    ADD COLUMN actual_value TEXT,
    ADD COLUMN resolved_by VARCHAR(100),
    ADD COLUMN resolved_at TIMESTAMP WITH TIME ZONE;

ALTER TABLE manuscript_qc_errors
    ALTER COLUMN category DROP DEFAULT,
    ALTER COLUMN severity DROP DEFAULT;

CREATE INDEX idx_manuscript_qc_errors_question_id ON manuscript_qc_errors(question_id);
