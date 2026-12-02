-- Preview Manuscript: between Receiving Manuscript and Digital Typing, someone checks every page's
-- orientation and turns the wrong ones. Digital Typing refuses a manuscript until its preview is
-- saved. The uploaded file is kept (original_file_path); file_path then points at the turned copy,
-- so extraction, QC and the document viewers all use it.
ALTER TABLE manuscript_processing_transactions
    ADD COLUMN preview_confirmed BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN preview_confirmed_by VARCHAR(100),
    ADD COLUMN preview_confirmed_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN original_file_path VARCHAR(500),
    -- JSON array, one entry per page: the clockwise turn (0/90/180/270) the AI suggests, or null
    -- where it could not tell. Cleared whenever the file changes.
    ADD COLUMN orientation_suggestions TEXT,
    ADD COLUMN orientation_checked_at TIMESTAMP WITH TIME ZONE;

-- Manuscripts already typed (or being typed) went through before this step existed.
UPDATE manuscript_processing_transactions
   SET preview_confirmed = TRUE
 WHERE status <> 'PENDING_PROCESSING';
