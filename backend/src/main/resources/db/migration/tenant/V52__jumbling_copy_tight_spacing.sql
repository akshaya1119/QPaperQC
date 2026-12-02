-- "As Per Excel": a set that needs more pages than the original gets tighter spacing so it keeps the same
-- page count — the padding above/below question text (bilingual) or the gap between boxes (single-language),
-- in points. NULL = the set fitted without it.
ALTER TABLE jumbling_run_copies ADD COLUMN tight_spacing DOUBLE PRECISION;
