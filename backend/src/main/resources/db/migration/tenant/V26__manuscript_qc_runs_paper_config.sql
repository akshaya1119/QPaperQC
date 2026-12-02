-- Nullable: existing runs (and any future run started without picking one) simply have none —
-- the Error Processing screen requires a selection before "Run Error Check" is enabled, but that's
-- a frontend gate, not a DB constraint, so old data never breaks.
ALTER TABLE manuscript_qc_runs
    ADD COLUMN paper_config_id UUID REFERENCES paper_config_masters(paper_config_id);
