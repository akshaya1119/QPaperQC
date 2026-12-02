-- Paper Config gains a third paper type: MIXED — a paper in several languages (e.g. translated
-- Hindi/English sections plus Sanskrit and Urdu alternative sections). Field1 lists every language.
-- Page Count Master keeps only SINGLE / BILINGUAL (no typesetting layout for mixed papers yet).
ALTER TABLE paper_config_masters DROP CONSTRAINT IF EXISTS paper_config_masters_paper_type_check;
ALTER TABLE paper_config_masters ADD CONSTRAINT paper_config_masters_paper_type_check
    CHECK (paper_type IN ('SINGLE', 'BILINGUAL', 'MIXED'));
