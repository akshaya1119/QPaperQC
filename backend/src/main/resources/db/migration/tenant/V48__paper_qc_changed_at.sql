-- When Paper QC last added or renumbered a question. Question QC is allowed only once an error check
-- has run after that — otherwise the added questions were never checked.
ALTER TABLE manuscript_processing_transactions
    ADD COLUMN paper_qc_changed_at TIMESTAMP WITH TIME ZONE;
