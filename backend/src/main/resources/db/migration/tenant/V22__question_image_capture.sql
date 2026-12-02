-- Opt-in per manuscript (set at Receiving Manuscript time) — when false, extraction and QC
-- behave exactly as before this migration. See ExtractionPromptBuilder/GeminiExtractionClient.
ALTER TABLE manuscript_processing_transactions
    ADD COLUMN image_capture_enabled BOOLEAN NOT NULL DEFAULT FALSE;

-- Relative path (FileStorageService convention) to the cropped per-question diagram/image, if
-- Gemini detected one and the crop succeeded. Null whenever image capture wasn't enabled, no
-- image was detected, or the crop failed — never a hard failure of extraction itself.
ALTER TABLE extracted_questions
    ADD COLUMN image_path VARCHAR(500);
