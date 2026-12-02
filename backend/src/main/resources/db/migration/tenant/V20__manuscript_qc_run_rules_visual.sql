-- Error Processing screen's per-rule "Include manuscript images" toggle (currently only
-- meaningful for Duplicate question): recorded per run-rule for the same reason parameter is —
-- an audit later needs to know exactly which mode produced a given run's errors, since Normal vs
-- Visual mode can legitimately produce different results for the same manuscript.
ALTER TABLE manuscript_qc_run_rules ADD COLUMN visual BOOLEAN NOT NULL DEFAULT FALSE;
