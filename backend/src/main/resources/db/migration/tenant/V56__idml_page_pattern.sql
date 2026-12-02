-- "Questions on each page" changed on Export to IDML for this manuscript only (Page Count Master stays as it is).
-- NULL = follow Page Count Master; '' = no pattern (pages filled by question height); else "4,4,3,…".
ALTER TABLE master_content_batches
    ADD COLUMN idml_page_pattern VARCHAR(1000);
