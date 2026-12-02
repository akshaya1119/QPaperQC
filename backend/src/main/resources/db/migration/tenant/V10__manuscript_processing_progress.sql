ALTER TABLE manuscript_processing_transactions
    ADD COLUMN total_chunks INT,
    ADD COLUMN completed_chunks INT NOT NULL DEFAULT 0;
