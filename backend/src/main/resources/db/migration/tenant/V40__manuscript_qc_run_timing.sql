-- Error Processing PDF report states how long a run took — overall and per rule. Nullable: runs
-- recorded before this migration (or a run that failed mid-way) simply have no timing.
ALTER TABLE manuscript_qc_runs
    ADD COLUMN completed_at TIMESTAMP WITH TIME ZONE;

ALTER TABLE manuscript_qc_run_rules
    ADD COLUMN duration_ms BIGINT;
