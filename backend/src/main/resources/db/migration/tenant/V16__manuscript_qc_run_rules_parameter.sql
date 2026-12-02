-- Parameterized rules (Error Processing plan addendum): a run can now supply a whole-number
-- parameter per selected rule (e.g. "Maximum Number of Questions" = 100), and each rule's own
-- processor decides how to use it — the framework just persists it for audit/reproducibility.
ALTER TABLE manuscript_qc_run_rules
    ADD COLUMN parameter INT,
    ADD COLUMN verdict VARCHAR(20) NOT NULL DEFAULT 'NOT_AUTOMATED';

ALTER TABLE manuscript_qc_run_rules
    ALTER COLUMN verdict DROP DEFAULT;

-- The old boolean is superseded by verdict (NOT_AUTOMATED/PASS/FAIL) — processed=true collapses
-- to whichever of PASS/FAIL the run actually produced, processed=false becomes NOT_AUTOMATED.
UPDATE manuscript_qc_run_rules SET verdict = 'NOT_AUTOMATED' WHERE NOT processed;

ALTER TABLE manuscript_qc_run_rules
    DROP COLUMN processed;
