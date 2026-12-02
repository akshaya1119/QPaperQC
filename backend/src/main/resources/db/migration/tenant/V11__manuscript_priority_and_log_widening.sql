ALTER TABLE manuscript_processing_transactions
    ADD COLUMN priority INT NOT NULL DEFAULT 100,
    ADD COLUMN prioritized_by VARCHAR(100),
    ADD COLUMN prioritized_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN processing_started_by VARCHAR(100),
    ADD COLUMN processing_started_at TIMESTAMP WITH TIME ZONE;

CREATE INDEX idx_manuscript_processing_transactions_priority
    ON manuscript_processing_transactions (status, priority, created_at);

-- transaction_logs.record_id was UUID-only, but manuscript_processing_transactions.transaction_id
-- is a human-readable string ("PM-20260820-XXXXXX"), not a UUID — widen to text so manuscript
-- receiving/priority/processing actions can be logged through the same mechanism every other
-- master mutation already uses. Existing UUID values round-trip through text unchanged.
ALTER TABLE transaction_logs
    ALTER COLUMN record_id TYPE TEXT USING record_id::TEXT;
