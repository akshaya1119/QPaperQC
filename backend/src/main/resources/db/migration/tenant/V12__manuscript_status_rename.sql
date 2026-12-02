-- Renames the manuscript processing status vocabulary to match the new three-step spec
-- (Receiving Manuscript / Defining Priority / Digital Typing): a manuscript now sits at
-- PENDING_PROCESSING until an Operator explicitly claims it, rather than being auto-processed
-- the instant it's received. FAILED is unchanged — extraction failures are still terminal.
UPDATE manuscript_processing_transactions SET status = 'PENDING_PROCESSING' WHERE status = 'UPLOADED';
UPDATE manuscript_processing_transactions SET status = 'UNDER_PROCESSING' WHERE status = 'PROCESSING';
UPDATE manuscript_processing_transactions SET status = 'PROCESSED' WHERE status = 'COMPLETED';
