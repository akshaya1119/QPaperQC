-- Subject Master: Administrator-managed catalog of subject names, same mutable-row +
-- transaction_logs pattern as every other master. Receiving Manuscript now selects a subject
-- from this master instead of typing free text.
CREATE TABLE subject_masters (
    subject_id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    subject_name VARCHAR(200) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- manuscript_processing_transactions was just cleared out (see the Error Rule Master plan's
-- "clean start" cleanup), so this is a straight column swap rather than a backfill migration.
ALTER TABLE manuscript_processing_transactions DROP COLUMN subject;
ALTER TABLE manuscript_processing_transactions
    ADD COLUMN subject_id UUID NOT NULL REFERENCES subject_masters(subject_id);
