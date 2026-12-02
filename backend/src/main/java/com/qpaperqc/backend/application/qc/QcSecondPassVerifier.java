package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.application.TransactionLogService;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Second layer of safety for the LLM-based rules that need it (Duplicate Question,
 * Duplicate Option, Questions from subject): a first-pass call finds candidate violations across
 * many questions at once (cheap, batched); each candidate is then re-checked in isolation here with
 * a narrower prompt before it's ever persisted as a real error. Every verification — confirmed or
 * rejected — is logged to {@code transaction_logs} under entity type "ManuscriptQcSecondPass" so an
 * Administrator can see how often the second pass caught a false positive versus just confirmed the
 * first pass (added after the manuscript-data cleanup).
 */
@Component
public class QcSecondPassVerifier {

    /** A PDF (the manuscript) or PNG (a cropped figure) sent with the re-check. */
    public record Attachment(byte[] bytes, boolean isPdf) {
    }

    private static final Map<String, Object> CONFIRMATION_SCHEMA = Map.of(
            "type", "OBJECT",
            "properties", Map.of(
                    "confirmed", Map.of("type", "BOOLEAN"),
                    "reasoning", Map.of("type", "STRING")
            ),
            "required", List.of("confirmed", "reasoning")
    );

    private final GeminiQcClient geminiQcClient;
    private final TransactionLogService transactionLogService;

    public QcSecondPassVerifier(GeminiQcClient geminiQcClient, TransactionLogService transactionLogService) {
        this.geminiQcClient = geminiQcClient;
        this.transactionLogService = transactionLogService;
    }

    /**
     * @param ruleName          which rule's first pass produced this candidate (logged, not compared on)
     * @param candidateSnapshot the first-pass finding, exactly as produced — logged verbatim as the "before" state
     */
    /**
     * Like {@link #confirm}, for a rule whose re-check answers with more than yes/no (e.g. a
     * duplicate's DUPLICATE / PROBABLE_DUPLICATE / NOT_DUPLICATE verdict): asks with the rule's own
     * {@code schema}, logs the whole answer the same way, and returns it.
     */
    public JsonNode classify(QcProcessingContext context, String ruleName, Map<String, Object> candidateSnapshot,
                             String systemPrompt, String userText, Map<String, Object> schema) {
        JsonNode result = geminiQcClient.call(systemPrompt, userText, schema);

        Map<String, Object> before = new LinkedHashMap<>();
        before.put("rule", ruleName);
        before.put("candidate", candidateSnapshot);

        Map<String, Object> after = new LinkedHashMap<>();
        result.properties().forEach(field -> after.put(field.getKey(), field.getValue().asString("")));

        transactionLogService.record("ManuscriptQcSecondPass", context.runId(), "ADD", before, after, context.actorUsername());
        return result;
    }

    public boolean confirm(QcProcessingContext context, String ruleName, Map<String, Object> candidateSnapshot,
                            String systemPrompt, String userText) {
        return confirm(context, ruleName, candidateSnapshot, systemPrompt, userText, null);
    }

    /** Same, with something the re-check must look at alongside the text — e.g. a shared figure, or
     * the manuscript PDF it is printed in — so the second pass sees what the first pass saw. */
    public boolean confirm(QcProcessingContext context, String ruleName, Map<String, Object> candidateSnapshot,
                            String systemPrompt, String userText, Attachment attachment) {
        JsonNode result;
        if (attachment == null) {
            result = geminiQcClient.call(systemPrompt, userText, CONFIRMATION_SCHEMA);
        } else if (attachment.isPdf()) {
            result = geminiQcClient.callWithPdf(systemPrompt, userText, attachment.bytes(), CONFIRMATION_SCHEMA);
        } else {
            result = geminiQcClient.callWithImage(systemPrompt, userText, attachment.bytes(), CONFIRMATION_SCHEMA);
        }
        boolean confirmed = result.path("confirmed").asBoolean(false);
        String reasoning = result.path("reasoning").asString("");

        Map<String, Object> before = new LinkedHashMap<>();
        before.put("rule", ruleName);
        before.put("candidate", candidateSnapshot);

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("confirmed", confirmed);
        after.put("reasoning", reasoning);

        transactionLogService.record("ManuscriptQcSecondPass", context.runId(), "ADD", before, after, context.actorUsername());
        return confirmed;
    }
}
