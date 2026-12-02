-- Mixed-format bilingual papers: some sections print each question twice as a translated pair
-- (PAIRED), others print each question once in one language, running across both columns (SINGLE).
-- Null = not recorded (monolingual papers, and papers extracted before V43).
ALTER TABLE extracted_questions ADD COLUMN layout VARCHAR(10);
ALTER TABLE master_content_questions ADD COLUMN layout VARCHAR(10);

-- LEFT / RIGHT: the printed column a question starts in. Lets a single-language section be laid
-- out as on the page — the left-column and right-column questions side by side on one row.
ALTER TABLE extracted_questions ADD COLUMN print_column VARCHAR(5);
ALTER TABLE master_content_questions ADD COLUMN print_column VARCHAR(5);

-- Things the post-extraction consistency check wants a person to look at (one per line), e.g.
-- "Q12 is marked as a translated pair but only the HINDI copy was found" or a gap in numbering.
ALTER TABLE extraction_records ADD COLUMN review_notes TEXT;
