-- Bilingual papers: the Hindi column's font size, for the whole paper and per question (NULL = same as English).
ALTER TABLE master_content_batches ADD COLUMN idml_other_font_size DOUBLE PRECISION;
ALTER TABLE idml_question_formats ADD COLUMN other_font_size DOUBLE PRECISION;
