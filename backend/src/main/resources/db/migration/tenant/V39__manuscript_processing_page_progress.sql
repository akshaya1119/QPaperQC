-- Page-level extraction progress (finer than total_chunks/completed_chunks, which only move when
-- a whole multi-page Gemini call finishes) — populated live while each chunk's response streams in.
ALTER TABLE manuscript_processing_transactions
    ADD COLUMN total_pages INT,
    ADD COLUMN pages_processed INT NOT NULL DEFAULT 0,
    ADD COLUMN questions_found INT NOT NULL DEFAULT 0;
