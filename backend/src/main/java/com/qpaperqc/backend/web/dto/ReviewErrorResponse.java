package com.qpaperqc.backend.web.dto;

/** The reviewed error; {@code appliedTo} says where the correction was written ("question",
 * "option B") — null if it wasn't, with {@code applyNote} explaining why when it was asked for, and
 * {@code question} the question as saved when it was. */
public record ReviewErrorResponse(QcErrorResponse error, String appliedTo, String applyNote,
                                  com.qpaperqc.backend.application.AutoMasterTransferService.Completion completion,
                                  com.qpaperqc.backend.application.QuestionQcService.QuestionText question) {
}
