-- Which language groups each rule actually examined (e.g. "ENGLISH,HINDI"), so a report can show
-- "Hindi: checked, 0 errors" distinctly from a language that rule skipped. Null for older runs.
ALTER TABLE manuscript_qc_run_rules
    ADD COLUMN languages_checked VARCHAR(200);
