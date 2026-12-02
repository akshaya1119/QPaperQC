-- Parallel to extracted_question_options, by (question_id, option_index) — the label/marker
-- printed before each option in the source manuscript (e.g. "1", "A"), used by the "Option Order"
-- QC rule to check labeling-scheme consistency across a paper. Nullable/empty for every question
-- extracted before this migration, since prior extractions never captured it.
CREATE TABLE extracted_question_option_labels (
    question_id UUID NOT NULL REFERENCES extracted_questions(id) ON DELETE CASCADE,
    option_index INT NOT NULL,
    option_label VARCHAR(20),
    PRIMARY KEY (question_id, option_index)
);
