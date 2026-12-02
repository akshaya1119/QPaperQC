package com.qpaperqc.backend.web.dto;

import java.util.List;

/** Question QC's "Edit question": one copy's question text and its options, as typed. */
public record EditQuestionRequest(String question, List<String> options) {
}
