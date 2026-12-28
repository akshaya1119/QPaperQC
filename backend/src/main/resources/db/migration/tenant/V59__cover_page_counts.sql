-- Persist explicit front and back cover page counts per manuscript so users do not have to re-enter them.
ALTER TABLE manuscript_cover_designs
    ADD COLUMN IF NOT EXISTS front_cover_page_count INT,
    ADD COLUMN IF NOT EXISTS back_cover_page_count INT;
