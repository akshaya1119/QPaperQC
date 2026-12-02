package com.qpaperqc.backend.application.qc;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Starts empty until {@code QcRuleProcessor} beans exist — no rule has its detection logic
 * implemented yet (rules are added to the catalog and wired to a processor one at a time).
 * A rule with no matching processor is still
 * recorded as part of a run ({@code manuscript_qc_run_rules.processed = false}), it just detects
 * nothing.
 */
@Component
public class QcRuleProcessorRegistry {

    private final Map<String, QcRuleProcessor> byRuleName;

    public QcRuleProcessorRegistry(List<QcRuleProcessor> processors) {
        this.byRuleName = processors.stream()
                .collect(Collectors.toMap(QcRuleProcessor::ruleName, Function.identity()));
    }

    public Optional<QcRuleProcessor> find(String ruleName) {
        return Optional.ofNullable(byRuleName.get(ruleName));
    }
}
