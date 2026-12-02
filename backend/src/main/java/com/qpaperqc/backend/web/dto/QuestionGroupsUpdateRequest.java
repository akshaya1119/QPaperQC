package com.qpaperqc.backend.web.dto;

import com.qpaperqc.backend.application.extraction.QuestionGroupService;

import java.util.List;

/** The complete set of groups the reviewer wants — replaces the current set (see QuestionGroupService). */
public record QuestionGroupsUpdateRequest(List<QuestionGroupService.GroupEdit> groups) {
}
