package com.qpaperqc.backend.web.dto;

import java.util.List;
import java.util.Map;

/** Result of the "Number of Questions" rule, as re-checked from Paper QC. */
public record PaperQcCountResponse(boolean passed, int expected, Map<String, Integer> found, List<String> problems,
                                   int addedCount,
                                   com.qpaperqc.backend.application.AutoMasterTransferService.Completion completion) {
}
