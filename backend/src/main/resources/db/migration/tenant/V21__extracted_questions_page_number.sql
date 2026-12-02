-- Captures which manuscript page (1-indexed, absolute) each question was extracted from —
-- groundwork for a future split-screen manuscript viewer that can jump to the right page for a
-- given question/error. Nullable: older extraction records predate this column, and even a fresh
-- extraction leaves it null on the rare row where Gemini couldn't determine the page.
ALTER TABLE extracted_questions ADD COLUMN page_number INT;
