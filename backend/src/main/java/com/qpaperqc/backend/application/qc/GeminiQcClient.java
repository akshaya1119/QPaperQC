package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.application.ai.AiServiceMessages;
import com.qpaperqc.backend.application.ai.AiUsageRecorder;
import com.qpaperqc.backend.application.extraction.JsonBraceScanner;
import com.qpaperqc.backend.infrastructure.config.GeminiProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Gemini caller for QC detection (grammar, duplicates, subject-matching, correct-answer checks) —
 * separate from {@link com.qpaperqc.backend.application.extraction.GeminiExtractionClient} because
 * QC calls never need chunking the way a 75-100+ question extraction does; the two share the
 * retry/structured-JSON-schema request shape and, since a batched QC call describing many
 * questions at once can still hit the model's output token limit, the same truncation-recovery
 * approach (checking {@code finishReason}, salvaging complete array elements from a cut-off
 * response) via {@link JsonBraceScanner#recoverPartialArrayJson}. Text-only by default; {@link
 * #callWithPdf} additionally attaches the manuscript's source PDF for the one rule (so far) that
 * supports a visual-verification mode — see {@link QcRuleProcessor#supportsVisualVerification()}.
 *
 * <p>Every call is temperature 0.0 with a caller-supplied JSON response schema — same deterministic,
 * zero-hallucination-by-construction pattern design spec §2.3 requires of extraction: the model can
 * only emit fields the schema defines, and every prompt built on top of this client instructs it
 * to omit a finding rather than guess when uncertain.
 */
@Component
public class GeminiQcClient {

    private static final Logger log = LoggerFactory.getLogger(GeminiQcClient.class);
    private static final Set<Integer> RETRYABLE_STATUS_CODES = Set.of(408, 429, 500, 502, 503, 504);

    private final GeminiProperties properties;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;
    /** Null only in tests built without Spring. */
    private final AiUsageRecorder usageRecorder;

    public GeminiQcClient(GeminiProperties properties, ObjectMapper objectMapper) {
        this(properties, objectMapper, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public GeminiQcClient(GeminiProperties properties, ObjectMapper objectMapper, AiUsageRecorder usageRecorder) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.usageRecorder = usageRecorder;

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(30));
        requestFactory.setReadTimeout(Duration.ofSeconds(properties.httpTimeoutSeconds()));
        this.restClient = RestClient.builder()
                .requestFactory(requestFactory)
                .build();
    }

    /** MDC keys set by ManuscriptQcService (rule) and QcProcessingContext#markLanguageChecked
     * (language) on the run's thread, so each call's log line can say which rule/language it served
     * without widening every processor's call signature. */
    public static final String MDC_RULE = "qcRule";
    public static final String MDC_LANGUAGE = "qcLanguage";

    public JsonNode call(String systemPrompt, String userText, Map<String, Object> responseSchema) {
        Map<String, Object> requestBody = buildRequestBody(systemPrompt, userText, null, null, responseSchema);
        return execute(requestBody, "none");
    }

    /** Same as {@link #call}, plus the manuscript's source PDF attached alongside the text —
     * lets the model judge from the document as a human reviewer would (diagrams included). */
    public JsonNode callWithPdf(String systemPrompt, String userText, byte[] pdfBytes, Map<String, Object> responseSchema) {
        Map<String, Object> requestBody = buildRequestBody(systemPrompt, userText, pdfBytes, "application/pdf", responseSchema);
        return execute(requestBody, "pdf");
    }

    /** Same as {@link #call}, plus a single question's cropped diagram/image (see the
     * image-capture feature) attached alongside the text — for a rule that needs visual context
     * to judge just one question, without the cost of attaching the whole manuscript PDF. */
    public JsonNode callWithImage(String systemPrompt, String userText, byte[] imageBytes, Map<String, Object> responseSchema) {
        Map<String, Object> requestBody = buildRequestBody(systemPrompt, userText, imageBytes, "image/png", responseSchema);
        return execute(requestBody, "image");
    }

    /** A captioned image for {@link #callWithImages} — the caption (e.g. "Page 12") is sent as text just before it. */
    public record CaptionedImage(String caption, byte[] bytes, String mimeType) {
    }

    /** Same as {@link #call}, with several images attached, each after its own caption — e.g. a batch
     * of rendered manuscript pages for the page-orientation check. */
    public JsonNode callWithImages(String systemPrompt, String userText, List<CaptionedImage> images,
                                   Map<String, Object> responseSchema) {
        List<Object> parts = new ArrayList<>();
        parts.add(Map.of("text", userText));
        for (CaptionedImage image : images) {
            parts.add(Map.of("text", image.caption()));
            parts.add(Map.of("inline_data", inlineData(image.bytes(), image.mimeType())));
        }
        return execute(buildRequestBody(systemPrompt, parts, responseSchema), "images:" + images.size());
    }

    /**
     * One audit line per Gemini call — which rule and language it served, how long it took, how
     * the response ended, and how many findings came back ("-" for a response without a findings
     * array, e.g. a second-pass confirmation). Never logs prompt or response text (question text
     * must not reach the logs — design spec §2.7).
     */
    private JsonNode execute(Map<String, Object> requestBody, String attachment) {
        long startNanos = System.nanoTime();
        try {
            ParsedResponse parsed = parseResponse(callWithRetry(requestBody));
            JsonNode findings = parsed.json().path("findings");
            log.info("Gemini QC call: rule='{}', language={}, attachment={}, durationMs={}, finishReason={}, findings={}",
                    MDC.get(MDC_RULE), MDC.get(MDC_LANGUAGE), attachment, elapsedMs(startNanos),
                    parsed.finishReason(), findings.isArray() ? String.valueOf(findings.size()) : "-");
            return parsed.json();
        } catch (RuntimeException e) {
            log.warn("Gemini QC call FAILED: rule='{}', language={}, attachment={}, durationMs={}, error={}",
                    MDC.get(MDC_RULE), MDC.get(MDC_LANGUAGE), attachment, elapsedMs(startNanos), e.getMessage());
            throw e;
        }
    }

    private static long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    private record ParsedResponse(JsonNode json, String finishReason) {
    }

    private Map<String, Object> buildRequestBody(String systemPrompt, String userText, byte[] attachmentBytes,
                                                  String attachmentMimeType, Map<String, Object> responseSchema) {
        List<Object> parts = new ArrayList<>();
        parts.add(Map.of("text", userText));
        if (attachmentBytes != null) {
            parts.add(Map.of("inline_data", inlineData(attachmentBytes, attachmentMimeType)));
        }
        return buildRequestBody(systemPrompt, parts, responseSchema);
    }

    private static Map<String, Object> inlineData(byte[] bytes, String mimeType) {
        Map<String, Object> inlineData = new LinkedHashMap<>();
        inlineData.put("mime_type", mimeType);
        inlineData.put("data", Base64.getEncoder().encodeToString(bytes));
        return inlineData;
    }

    private Map<String, Object> buildRequestBody(String systemPrompt, List<Object> parts,
                                                  Map<String, Object> responseSchema) {
        Map<String, Object> userContent = new LinkedHashMap<>();
        userContent.put("role", "user");
        userContent.put("parts", parts);

        Map<String, Object> systemInstruction = Map.of("parts", List.of(Map.of("text", systemPrompt)));

        Map<String, Object> generationConfig = new LinkedHashMap<>();
        generationConfig.put("temperature", 0.0);
        generationConfig.put("responseMimeType", "application/json");
        generationConfig.put("responseSchema", responseSchema);
        generationConfig.put("maxOutputTokens", properties.maxOutputTokens());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("system_instruction", systemInstruction);
        body.put("contents", List.of(userContent));
        body.put("generationConfig", generationConfig);
        return body;
    }

    private String callWithRetry(Map<String, Object> requestBody) {
        String url = properties.url() + "/" + properties.model() + ":generateContent?key=" + properties.key();

        int attempt = 0;
        long waitedMs = 0;
        while (true) {
            try {
                return restClient.post()
                        .uri(url)
                        .body(requestBody)
                        .retrieve()
                        .body(String.class);
            } catch (RestClientResponseException e) {
                int status = e.getStatusCode().value();
                if (RETRYABLE_STATUS_CODES.contains(status) && attempt < properties.maxRetries()) {
                    waitedMs += backoffAndSleep(attempt);
                    attempt++;
                    continue;
                }
                throw translateHttpError(e);
            } catch (ResourceAccessException e) {
                if (attempt < properties.maxRetries()) {
                    waitedMs += backoffAndSleep(attempt);
                    attempt++;
                    continue;
                }
                throw new GeminiQcException(
                        "AI QC service timed out after " + properties.maxRetries()
                                + " retries (waited " + waitedMs + "ms).", e);
            }
        }
    }

    private long backoffAndSleep(int attempt) {
        long delayMs = Math.min(3000L * (1L << attempt), 20_000L);
        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
        return delayMs;
    }

    private GeminiQcException translateHttpError(RestClientResponseException e) {
        HttpStatusCode status = e.getStatusCode();
        String bodyMessage = extractErrorMessage(e.getResponseBodyAsString());
        log.warn("AI QC call failed (HTTP {}): {}", status.value(), bodyMessage);
        return new GeminiQcException("AI QC call failed (HTTP " + status.value() + "): "
                + AiServiceMessages.neutral(bodyMessage), e);
    }

    private String extractErrorMessage(String body) {
        try {
            JsonNode root = objectMapper.readTree(body);
            JsonNode message = root.path("error").path("message");
            return message.isMissingNode() ? body : message.asString();
        } catch (Exception e) {
            return body;
        }
    }

    private ParsedResponse parseResponse(String responseBody) {
        JsonNode root = objectMapper.readTree(responseBody);

        if (root.has("error")) {
            String serviceMessage = root.path("error").path("message").asString();
            log.warn("AI QC service returned an error: {}", serviceMessage);
            throw new GeminiQcException("AI QC service returned an error: " + AiServiceMessages.neutral(serviceMessage));
        }

        if (usageRecorder != null) {
            String rule = MDC.get(MDC_RULE);
            usageRecorder.record(properties.model(), rule == null ? "Error check" : rule, root);
        }

        JsonNode candidate = root.path("candidates").path(0);
        String finishReason = candidate.path("finishReason").asString(null);
        boolean truncated = "MAX_TOKENS".equals(finishReason);
        String text = candidate.path("content").path("parts").path(0).path("text").asString("");
        String cleaned = JsonBraceScanner.extractBalancedJson(text);

        try {
            return new ParsedResponse(objectMapper.readTree(cleaned), finishReason);
        } catch (Exception e) {
            // A batched QC call describing many questions at once can be long enough to hit the
            // model's output token limit mid-string — same failure mode extraction already
            // recovers from. Salvage whatever complete findings were generated rather than
            // failing the whole run over a large paper producing a long response.
            if (truncated) {
                log.warn("QC response truncated (MAX_TOKENS) — recovering partial findings; some may be missing.");
                try {
                    return new ParsedResponse(objectMapper.readTree(JsonBraceScanner.recoverPartialArrayJson(text)), finishReason);
                } catch (Exception recoveryFailure) {
                    throw new GeminiQcException("AI QC service response was truncated and could not be recovered", recoveryFailure);
                }
            }
            throw new GeminiQcException("AI QC service returned malformed JSON", e);
        }
    }
}
