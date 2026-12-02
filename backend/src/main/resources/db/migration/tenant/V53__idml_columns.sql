-- Single-language papers can be exported to IDML in one column or two (down the left column, then
-- the right). The choice is remembered per manuscript, like the font size, so the next export and
-- its "Check layout" start from it. NULL = one column (the original layout).
ALTER TABLE master_content_batches
    ADD COLUMN idml_columns VARCHAR(20) CHECK (idml_columns IN ('ONE_COLUMN', 'TWO_COLUMN'));
