package com.qpaperqc.backend.application.extraction;

import com.qpaperqc.backend.application.ai.AiServiceMessages;
import com.qpaperqc.backend.application.ai.AiUsageRecorder;
import com.qpaperqc.backend.infrastructure.config.GeminiProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class GeminiExtractionClient {

    private static final Logger log = LoggerFactory.getLogger(GeminiExtractionClient.class);
    private static final Set<Integer> RETRYABLE_STATUS_CODES = Set.of(408, 429, 500, 502, 503, 504);

    private final GeminiProperties properties;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;
    /** Null only in tests built without Spring. */
    private final AiUsageRecorder usageRecorder;

    public GeminiExtractionClient(GeminiProperties properties, ObjectMapper objectMapper) {
        this(properties, objectMapper, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public GeminiExtractionClient(GeminiProperties properties, ObjectMapper objectMapper, AiUsageRecorder usageRecorder) {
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

    /**
     * Receives live progress while a chunk's response streams in. {@code highestPage} is relative
     * to the PDF bytes that were sent (1-indexed, as Gemini reports it), or 0 if no page has been
     * seen yet. Called on the thread running {@link #extractChunk}. A retried call starts its
     * counts over from zero, so listeners should treat these as hints, not monotonic totals.
     */
    @FunctionalInterface
    public interface StreamProgressListener {
        void onProgress(int highestPage, int questionsSoFar);
    }

    private record StreamedResponse(String text, String finishReason) {
    }

    public GeminiChunkResult extractChunk(byte[] pdfBytes, PaperLanguage paperLanguage, ExtractionOptions options,
                                          StreamProgressListener progressListener) {
        Map<String, Object> requestBody = buildRequestBody(pdfBytes, paperLanguage, options);
        StreamedResponse response = callWithRetry(requestBody, progressListener);
        return parseResponse(response.text(), response.finishReason());
    }

    private Map<String, Object> buildRequestBody(byte[] pdfBytes, PaperLanguage paperLanguage, ExtractionOptions options) {
        Map<String, Object> inlineData = new LinkedHashMap<>();
        inlineData.put("mime_type", "application/pdf");
        inlineData.put("data", Base64.getEncoder().encodeToString(pdfBytes));

        Map<String, Object> pdfPart = Map.of("inline_data", inlineData);
        Map<String, Object> textPart = Map.of("text", ExtractionPromptBuilder.userTurnText());

        Map<String, Object> userContent = new LinkedHashMap<>();
        userContent.put("role", "user");
        userContent.put("parts", List.of(textPart, pdfPart));

        Map<String, Object> systemInstruction = Map.of(
                "parts", List.of(Map.of("text", ExtractionPromptBuilder.systemPrompt(paperLanguage, options))));

        Map<String, Object> generationConfig = new LinkedHashMap<>();
        generationConfig.put("temperature", 0.0);
        generationConfig.put("responseMimeType", "application/json");
        generationConfig.put("responseSchema", responseSchema(options));
        generationConfig.put("maxOutputTokens", properties.maxOutputTokens());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("system_instruction", systemInstruction);
        body.put("contents", List.of(userContent));
        body.put("generationConfig", generationConfig);
        return body;
    }

    private Map<String, Object> responseSchema(ExtractionOptions options) {
        Map<String, Object> questionItemProperties = new LinkedHashMap<>();
        questionItemProperties.put("questionNumber", Map.of("type", "STRING"));
        questionItemProperties.put("language", Map.of("type", "STRING", "nullable", true));
        questionItemProperties.put("question", Map.of("type", "STRING"));
        questionItemProperties.put("options", Map.of("type", "ARRAY", "items", Map.of("type", "STRING")));
        questionItemProperties.put("optionLabels", Map.of("type", "ARRAY", "items", Map.of("type", "STRING", "nullable", true)));
        questionItemProperties.put("correctAnswer", Map.of("type", "STRING", "nullable", true));
        questionItemProperties.put("page", Map.of("type", "INTEGER", "nullable", true));
        questionItemProperties.put("groupRef", Map.of("type", "STRING", "nullable", true));
        questionItemProperties.put("layout", Map.of("type", "STRING", "nullable", true, "enum", List.of("PAIRED", "SINGLE")));
        questionItemProperties.put("column", Map.of("type", "STRING", "nullable", true, "enum", List.of("LEFT", "RIGHT")));

        // "layout" right after "questionNumber": the PAIRED/SINGLE decision is made before the
        // language tag and text, so the tag can follow from it.
        List<String> ordering = new ArrayList<>(
                List.of("questionNumber", "layout", "column", "language", "question", "options", "optionLabels", "correctAnswer", "page", "groupRef"));

        if (options.imageCapture()) {
            questionItemProperties.put("hasImage", Map.of("type", "BOOLEAN", "nullable", true));

            questionItemProperties.put("imageBox", imageBoxSchema());

            ordering.add("hasImage");
            ordering.add("imageBox");
        }

        Map<String, Object> questionItem = new LinkedHashMap<>();
        questionItem.put("type", "OBJECT");
        questionItem.put("properties", questionItemProperties);
        questionItem.put("propertyOrdering", ordering);
        questionItem.put("required", List.of("questionNumber", "question", "options"));

        Map<String, Object> questionsArray = Map.of("type", "ARRAY", "items", questionItem);

        Map<String, Object> schemaProperties = new LinkedHashMap<>();
        schemaProperties.put("groups", Map.of("type", "ARRAY", "items", groupItemSchema(options)));
        schemaProperties.put("questions", questionsArray);

        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "OBJECT");
        schema.put("properties", schemaProperties);
        // Groups first: a passage is printed before its questions, so it should stream (and, on a
        // truncated response, survive) before them.
        schema.put("propertyOrdering", List.of("groups", "questions"));
        schema.put("required", List.of("groups", "questions"));
        return schema;
    }

    private Map<String, Object> groupItemSchema(ExtractionOptions options) {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("groupRef", Map.of("type", "STRING"));
        properties.put("kind", Map.of("type", "STRING", "enum",
                options.sectioned() ? List.of("PASSAGE", "FIGURE", "SECTION") : List.of("PASSAGE", "FIGURE")));
        properties.put("language", Map.of("type", "STRING", "nullable", true));
        properties.put("heading", Map.of("type", "STRING", "nullable", true));
        properties.put("text", Map.of("type", "STRING", "nullable", true));
        properties.put("page", Map.of("type", "INTEGER", "nullable", true));
        List<String> ordering = new ArrayList<>(List.of("groupRef", "kind", "language", "heading", "text", "page"));
        if (options.imageCapture()) {
            properties.put("imageBox", imageBoxSchema());
            ordering.add("imageBox");
        }

        Map<String, Object> item = new LinkedHashMap<>();
        item.put("type", "OBJECT");
        item.put("properties", properties);
        item.put("propertyOrdering", ordering);
        item.put("required", List.of("groupRef", "kind"));
        return item;
    }

    /** Streams (SSE) rather than waiting for the whole response, purely so progress can be
     * reported while a multi-page chunk is still being transcribed — the concatenated text is
     * identical to what a non-streaming generateContent call would have returned. */
    private StreamedResponse callWithRetry(Map<String, Object> requestBody, StreamProgressListener progressListener) {
        String url = properties.url() + "/" + properties.model() + ":streamGenerateContent?alt=sse&key=" + properties.key();

        int attempt = 0;
        long waitedMs = 0;
        while (true) {
            try {
                return restClient.post()
                        .uri(url)
                        .body(requestBody)
                        .exchange((request, response) -> readStream(response, progressListener));
            } catch (RestClientResponseException e) {
                int status = e.getStatusCode().value();
                if (RETRYABLE_STATUS_CODES.contains(status) && attempt < properties.maxRetries()) {
                    waitedMs += backoffAndSleep(attempt);
                    attempt++;
                    continue;
                }
                throw translateHttpError(e);
            } catch (TemporaryServiceError e) {
                // The service started answering, then reported a temporary problem mid-stream (e.g.
                // "The request timed out") — start this chunk again, as for a timeout before streaming.
                if (attempt < properties.maxRetries()) {
                    log.warn("AI extraction stream interrupted ({}), retrying (attempt {} of {})",
                            e.getMessage(), attempt + 1, properties.maxRetries());
                    waitedMs += backoffAndSleep(attempt);
                    attempt++;
                    continue;
                }
                throw new GeminiExtractionException(e.getMessage() + " (after " + properties.maxRetries() + " retries)", e);
            } catch (ResourceAccessException e) {
                // Wraps connect/read timeouts and other IOExceptions for RestClient.
                if (attempt < properties.maxRetries()) {
                    waitedMs += backoffAndSleep(attempt);
                    attempt++;
                    continue;
                }
                throw new GeminiExtractionException(
                        "AI extraction service timed out after " + properties.maxRetries()
                                + " retries (waited " + waitedMs + "ms).", e);
            }
        }
    }

    /**
     * exchange() doesn't apply RestClient's default status handling, so an error status is turned
     * into the same RestClientResponseException that retrieve() would have thrown — keeping the
     * retry/translateHttpError logic in callWithRetry unchanged. A mid-stream IOException surfaces
     * from exchange() as a ResourceAccessException, which callWithRetry already retries.
     */
    private StreamedResponse readStream(ClientHttpResponse response, StreamProgressListener progressListener)
            throws IOException {
        if (response.getStatusCode().isError()) {
            throw new RestClientResponseException(
                    "AI extraction call failed (HTTP " + response.getStatusCode().value() + ")",
                    response.getStatusCode(), response.getStatusText(), response.getHeaders(),
                    response.getBody().readAllBytes(), StandardCharsets.UTF_8);
        }

        StringBuilder text = new StringBuilder();
        String finishReason = null;
        JsonNode lastUsage = null; // each event repeats the running usage; the last one is the call's total
        StreamProgressScanner scanner = new StreamProgressScanner();
        BufferedReader reader = new BufferedReader(new InputStreamReader(response.getBody(), StandardCharsets.UTF_8));
        String line;
        while ((line = reader.readLine()) != null) {
            // Each SSE event is a single "data: {GenerateContentResponse}" line; blank separator
            // lines and anything else are ignored.
            if (!line.startsWith("data:")) {
                continue;
            }
            String payload = line.substring("data:".length()).trim();
            if (payload.isEmpty()) {
                continue;
            }

            JsonNode event = objectMapper.readTree(payload);
            if (event.has("error")) {
                JsonNode error = event.path("error");
                String serviceMessage = error.path("message").asString();
                log.warn("AI extraction service returned an error: {}", serviceMessage);
                String message = "AI extraction service returned an error: " + AiServiceMessages.neutral(serviceMessage);
                if (isTemporary(error)) {
                    throw new TemporaryServiceError(message);
                }
                throw new GeminiExtractionException(message);
            }

            if (event.has("usageMetadata")) {
                lastUsage = event;
            }
            JsonNode candidate = event.path("candidates").path(0);
            for (JsonNode part : candidate.path("content").path("parts")) {
                if (part.path("thought").asBoolean(false)) {
                    continue;
                }
                text.append(part.path("text").asString(""));
            }
            String eventFinishReason = candidate.path("finishReason").asString(null);
            if (eventFinishReason != null) {
                finishReason = eventFinishReason;
            }

            if (scanner.scan(text)) {
                try {
                    progressListener.onProgress(scanner.highestPage(), scanner.questionCount());
                } catch (RuntimeException e) {
                    // Progress is cosmetic — never let a failed progress write kill the extraction.
                    log.warn("Extraction progress listener failed: {}", e.getMessage());
                }
            }
        }
        if (usageRecorder != null && lastUsage != null) {
            usageRecorder.record(properties.model(), "Digital Typing", lastUsage);
        }
        return new StreamedResponse(text.toString(), finishReason);
    }

    private static final Set<String> TEMPORARY_STATUSES = Set.of(
            "DEADLINE_EXCEEDED", "UNAVAILABLE", "RESOURCE_EXHAUSTED", "INTERNAL", "ABORTED");

    /** An error the service reports mid-stream that is worth trying again: a timeout, overload or outage. */
    static boolean isTemporary(JsonNode error) {
        int code = error.path("code").asInt(0);
        String status = error.path("status").asString("");
        String message = error.path("message").asString("").toLowerCase(java.util.Locale.ROOT);
        return RETRYABLE_STATUS_CODES.contains(code) || TEMPORARY_STATUSES.contains(status)
                || message.contains("timed out") || message.contains("try again") || message.contains("overloaded");
    }

    /** A temporary error reported inside the stream — retried by {@link #callWithRetry}. */
    static final class TemporaryServiceError extends GeminiExtractionException {
        TemporaryServiceError(String message) {
            super(message);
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

    private GeminiExtractionException translateHttpError(RestClientResponseException e) {
        HttpStatusCode status = e.getStatusCode();
        String bodyMessage = extractErrorMessage(e.getResponseBodyAsString());
        log.warn("AI extraction call failed (HTTP {}): {}", status.value(), bodyMessage);
        return new GeminiExtractionException(
                "AI extraction call failed (HTTP " + status.value() + "): " + AiServiceMessages.neutral(bodyMessage), e);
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

    private Map<String, Object> imageBoxSchema() {
        Map<String, Object> boxProperties = new LinkedHashMap<>();
        boxProperties.put("x", Map.of("type", "NUMBER"));
        boxProperties.put("y", Map.of("type", "NUMBER"));
        boxProperties.put("width", Map.of("type", "NUMBER"));
        boxProperties.put("height", Map.of("type", "NUMBER"));

        Map<String, Object> imageBoxSchema = new LinkedHashMap<>();
        imageBoxSchema.put("type", "OBJECT");
        imageBoxSchema.put("properties", boxProperties);
        imageBoxSchema.put("propertyOrdering", List.of("x", "y", "width", "height"));
        imageBoxSchema.put("required", List.of("x", "y", "width", "height"));
        imageBoxSchema.put("nullable", true);
        return imageBoxSchema;
    }

    private GeminiChunkResult parseResponse(String text, String finishReason) {
        boolean truncated = "MAX_TOKENS".equals(finishReason);

        String cleaned = JsonBraceScanner.extractBalancedJson(text);

        JsonNode parsed;
        try {
            parsed = objectMapper.readTree(cleaned);
        } catch (Exception e) {
            // Tail was cut off mid-object — also counts as truncated (§6 step 5).
            String recovered = JsonBraceScanner.recoverPartialQuestionsJson(text);
            parsed = objectMapper.readTree(recovered);
            truncated = true;
        }

        List<QuestionRow> rows = mapQuestions(parsed.path("questions"));
        JsonNode groupsNode = parsed.has("groups") ? parsed.path("groups") : recoverGroups(text);
        return new GeminiChunkResult(rows, mapGroups(groupsNode), truncated);
    }

    /** A truncated response's recovered payload only keeps "questions" — but "groups" streams
     * first, so it is usually complete; salvage it if it is. */
    private JsonNode recoverGroups(String text) {
        int keyIndex = text.indexOf("\"groups\"");
        int arrayStart = keyIndex < 0 ? -1 : text.indexOf('[', keyIndex);
        if (arrayStart < 0) {
            return objectMapper.createArrayNode();
        }
        try {
            return objectMapper.readTree(JsonBraceScanner.extractBalancedJson(text.substring(arrayStart)));
        } catch (Exception e) {
            return objectMapper.createArrayNode();
        }
    }

    private List<QuestionGroupRow> mapGroups(JsonNode groupsNode) {
        List<QuestionGroupRow> groups = new ArrayList<>();
        if (!groupsNode.isArray()) {
            return groups;
        }
        for (JsonNode g : groupsNode) {
            String ref = blankToNull(g.path("groupRef").asString(null));
            String kind = blankToNull(g.path("kind").asString(null));
            if (ref == null || !("PASSAGE".equals(kind) || "FIGURE".equals(kind) || "SECTION".equals(kind))) {
                continue;
            }
            // A section's instruction keeps its text, like a passage; a figure has none.
            String text = "FIGURE".equals(kind) ? null : sanitizePassage(blankToNull(g.path("text").asString(null)));
            JsonNode pageNode = g.path("page");
            groups.add(new QuestionGroupRow(ref, kind, blankToNull(g.path("language").asString(null)),
                    sanitizeExtracted(blankToNull(g.path("heading").asString(null))), text,
                    pageNode.isNumber() ? pageNode.asInt() : null, imageBox(g.path("imageBox"))));
        }
        return groups;
    }

    /** Line by line, so math normalisation can't merge across the passage's preserved line breaks. */
    private String sanitizePassage(String text) {
        if (text == null) {
            return null;
        }
        return java.util.Arrays.stream(text.split("\\R", -1))
                .map(line -> line.isBlank() ? line : sanitizeExtracted(line))
                .collect(java.util.stream.Collectors.joining("\n"));
    }

    private List<QuestionRow> mapQuestions(JsonNode questionsNode) {
        List<QuestionRow> rows = new ArrayList<>();
        if (!questionsNode.isArray()) {
            return rows;
        }
        for (JsonNode q : questionsNode) {
            String questionNumber = blankToNull(q.path("questionNumber").asString(null));
            String language = blankToNull(q.path("language").asString(null));
            String question = sanitizeExtracted(blankToNull(q.path("question").asString(null)));
            String correctAnswer = sanitizeExtracted(blankToNull(q.path("correctAnswer").asString(null)));

            List<String> options = new ArrayList<>();
            JsonNode optionsNode = q.path("options");
            if (optionsNode.isArray()) {
                for (JsonNode option : optionsNode) {
                    options.add(sanitizeExtracted(option.asString("")));
                }
            }

            List<String> optionLabels = new ArrayList<>();
            JsonNode optionLabelsNode = q.path("optionLabels");
            if (optionLabelsNode.isArray()) {
                for (JsonNode label : optionLabelsNode) {
                    optionLabels.add(blankToNull(label.asString(null)));
                }
            }

            JsonNode pageNode = q.path("page");
            Integer page = pageNode.isNumber() ? pageNode.asInt() : null;

            JsonNode hasImageNode = q.path("hasImage");
            Boolean hasImage = hasImageNode.isBoolean() ? hasImageNode.asBoolean() : null;

            QuestionRow.ImageBox imageBox = imageBox(q.path("imageBox"));
            String groupRef = blankToNull(q.path("groupRef").asString(null));
            String layout = blankToNull(q.path("layout").asString(null));
            if (layout != null && !QuestionRow.PAIRED.equals(layout) && !QuestionRow.SINGLE.equals(layout)) {
                layout = null;
            }

            String column = blankToNull(q.path("column").asString(null));
            if (column != null && !QuestionRow.LEFT.equals(column) && !QuestionRow.RIGHT.equals(column)) {
                column = null;
            }

            rows.add(new QuestionRow(questionNumber, language, question, options, optionLabels, correctAnswer,
                    page, hasImage, imageBox, groupRef, layout, column));
        }
        return rows;
    }

    private QuestionRow.ImageBox imageBox(JsonNode boxNode) {
        if (boxNode.isObject()
                && boxNode.path("x").isNumber() && boxNode.path("y").isNumber()
                && boxNode.path("width").isNumber() && boxNode.path("height").isNumber()) {
            return new QuestionRow.ImageBox(
                    boxNode.path("x").asDouble(), boxNode.path("y").asDouble(),
                    boxNode.path("width").asDouble(), boxNode.path("height").asDouble());
        }
        return null;
    }

    private String blankToNull(String value) {
        return (value == null || value.isBlank()) ? null : value;
    }

    /** Order matters: both fixes must run before normalize(), which is a no-op once "$" is
     * already present and so can never repair a mis-delimited (rather than missing) wrapper. */
    private String sanitizeExtracted(String value) {
        String cleaned = LatexAutoDelimiter.stripSpuriousBlankMath(value);
        cleaned = LatexAutoDelimiter.convertBareScriptDigits(cleaned);
        return LatexAutoDelimiter.normalize(cleaned);
    }
}
