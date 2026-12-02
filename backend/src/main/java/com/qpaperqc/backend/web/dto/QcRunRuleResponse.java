package com.qpaperqc.backend.web.dto;

import java.util.List;
import java.util.UUID;

public record QcRunRuleResponse(
        UUID ruleId,
        String ruleName,
        Integer parameter,
        boolean visual,
        String verdict,
        List<String> languagesChecked // null for runs recorded before languages were tracked
) {
}
