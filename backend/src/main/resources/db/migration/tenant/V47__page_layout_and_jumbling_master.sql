-- Export to IDML fills pages by height; the font size last used to export a manuscript is kept so
-- the next export (and its "Check layout") starts from it. NULL = the template's 12 pt.
ALTER TABLE master_content_batches
    ADD COLUMN idml_font_size NUMERIC(4, 1);

-- Jumbling follows the pages as the visual-QC reviewer left them in InDesign (a reviewer may move
-- questions between pages): each imported question's content page and its place on that page, and
-- each content page's filled height (comma-separated, in points, page 1 first). NULL on imports made
-- before this — those keep the Page Count Master's fixed questions per page.
ALTER TABLE idml_import_questions
    ADD COLUMN page_number INT,
    ADD COLUMN position_on_page INT;

ALTER TABLE idml_import_batches
    ADD COLUMN content_page_heights TEXT;

-- Jumbling Master: one row of settings. last_page_fill_percent — the last content page may be part
-- of a page-jumbling rule only when its content is at least this % as tall as the least-filled of
-- the other content pages (otherwise it always stays last).
CREATE TABLE jumbling_masters (
    jumbling_master_id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    last_page_fill_percent INT NOT NULL DEFAULT 90 CHECK (last_page_fill_percent BETWEEN 1 AND 100),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by VARCHAR(255)
);

INSERT INTO jumbling_masters (last_page_fill_percent) VALUES (90);
