package com.qpaperqc.backend.application.jumbling;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingKeyExportBatch;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingKeyExportCopy;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingMasterKey;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingMasterKeyEntry;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingRun;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingRunCopy;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.JumblingKeyExportBatchRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.JumblingMasterKeyRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.JumblingRunRepository;
import com.qpaperqc.backend.infrastructure.storage.FileStorageService;
import com.qpaperqc.backend.infrastructure.tenant.TenantContext;
import com.qpaperqc.backend.web.dto.JumblingAnswerKeyStatusResponse;
import com.qpaperqc.backend.web.dto.JumblingAnswerKeyUploadResponse;
import com.qpaperqc.backend.web.dto.JumblingKeyGenerateRequest;
import com.qpaperqc.backend.web.dto.JumblingKeyGenerateResponse;
import com.qpaperqc.backend.web.dto.QuestionMapping;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Answer Keys: upload the master's correct-answer-per-question CSV once, then derive each jumbled
 * copy's own key from it — a copy's correct answer for a renumbered question is wherever the
 * original correct option physically landed after jumbling, found via the same {@link
 * QuestionMapping} the mapping-table screen already shows, not recomputed independently.
 */
@Service
public class JumblingAnswerKeyService {

    private static final String REQUIRED_EXTENSION = ".pdf";

    private final JumblingRunRepository jumblingRunRepository;
    private final JumblingMasterKeyRepository jumblingMasterKeyRepository;
    private final JumblingKeyExportBatchRepository jumblingKeyExportBatchRepository;
    private final JumblingContextResolver contextResolver;
    private final FileStorageService fileStorageService;

    public JumblingAnswerKeyService(JumblingRunRepository jumblingRunRepository,
                                     JumblingMasterKeyRepository jumblingMasterKeyRepository,
                                     JumblingKeyExportBatchRepository jumblingKeyExportBatchRepository,
                                     JumblingContextResolver contextResolver,
                                     FileStorageService fileStorageService) {
        this.jumblingRunRepository = jumblingRunRepository;
        this.jumblingMasterKeyRepository = jumblingMasterKeyRepository;
        this.jumblingKeyExportBatchRepository = jumblingKeyExportBatchRepository;
        this.contextResolver = contextResolver;
        this.fileStorageService = fileStorageService;
    }

    @Transactional(readOnly = true)
    public byte[] downloadTemplate(String transactionId) {
        JumblingContextResolver.Context ctx = contextResolver.resolveForLatest(transactionId);
        List<String> questionNumbers = orderedQuestionNumbers(ctx);

        StringBuilder csv = new StringBuilder("Question Number,Correct Answer\n");
        for (String questionNumber : questionNumbers) {
            csv.append(questionNumber).append(",\n");
        }
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    @Transactional
    public JumblingAnswerKeyUploadResponse uploadMasterKey(String transactionId, MultipartFile file, String actorUsername) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("No file uploaded");
        }

        JumblingContextResolver.Context ctx = contextResolver.resolveForLatest(transactionId);
        Set<String> expectedQuestionNumbers = Set.copyOf(orderedQuestionNumbers(ctx));

        List<ParsedEntry> parsedEntries = parseCsv(file);
        Set<String> actualQuestionNumbers = parsedEntries.stream().map(ParsedEntry::questionNumber).collect(Collectors.toSet());
        if (!expectedQuestionNumbers.equals(actualQuestionNumbers)) {
            throw new IllegalArgumentException(
                    "Uploaded file's questions (" + actualQuestionNumbers.size() + ") do not match this manuscript's "
                            + "questions (" + expectedQuestionNumbers.size() + ") — wrong file, or downloaded before the latest content?");
        }

        for (ParsedEntry entry : parsedEntries) {
            if (entry.correctAnswer().isBlank()) {
                throw new IllegalArgumentException("Question " + entry.questionNumber() + " has no answer filled in");
            }
            List<String> realLabels = ctx.optionLabelsByQuestionNumber().getOrDefault(entry.questionNumber(), List.of());
            if (!realLabels.contains(entry.correctAnswer())) {
                throw new IllegalArgumentException("Question " + entry.questionNumber() + "'s answer \""
                        + entry.correctAnswer() + "\" is not one of its real options (" + String.join(", ", realLabels) + ")");
            }
        }

        JumblingMasterKey masterKey = new JumblingMasterKey();
        masterKey.setTransactionId(transactionId);
        masterKey.setUploadedBy(actorUsername);
        for (ParsedEntry entry : parsedEntries) {
            masterKey.addEntry(new JumblingMasterKeyEntry(entry.questionNumber(), entry.correctAnswer()));
        }
        JumblingMasterKey saved = jumblingMasterKeyRepository.saveAndFlush(masterKey);

        return new JumblingAnswerKeyUploadResponse(parsedEntries.size(), saved.getUploadedBy(), saved.getUploadedAt());
    }

    @Transactional(readOnly = true)
    public JumblingAnswerKeyStatusResponse getLatestStatus(String transactionId) {
        return jumblingMasterKeyRepository.findTopByTransactionIdOrderByUploadedAtDesc(transactionId)
                .map(key -> new JumblingAnswerKeyStatusResponse(true, key.getEntries().size(), key.getUploadedBy(), key.getUploadedAt()))
                .orElse(new JumblingAnswerKeyStatusResponse(false, 0, null, null));
    }

    @Transactional
    public JumblingKeyGenerateResponse generateKeys(String transactionId, JumblingKeyGenerateRequest request, String actorUsername) {
        JumblingRun run = jumblingRunRepository.findTopByTransactionIdOrderByGeneratedAtDesc(transactionId)
                .orElseThrow(() -> new NoSuchElementException("No jumbling run found for " + transactionId));
        if (run.getAcceptedBy() == null) {
            throw new IllegalStateException("This jumbling run hasn't been accepted yet — click Accept before generating keys");
        }
        JumblingMasterKey masterKey = jumblingMasterKeyRepository.findTopByTransactionIdOrderByUploadedAtDesc(transactionId)
                .orElseThrow(() -> new NoSuchElementException("No master answer key has been uploaded yet for " + transactionId));

        Map<String, String> masterAnswerByQuestion = masterKey.getEntries().stream()
                .collect(Collectors.toMap(JumblingMasterKeyEntry::getQuestionNumber, JumblingMasterKeyEntry::getCorrectAnswer));

        JumblingContextResolver.Context ctx = contextResolver.resolveForLatest(transactionId);
        Map<Integer, JumblingRunCopy> copiesByIndex = run.getCopies().stream()
                .collect(Collectors.toMap(JumblingRunCopy::getCopyIndex, c -> c));

        String subfolder = fileStorageService.sanitizeSubfolderSegment(request.destinationSubfolder());
        String baseDir = "idml-jumbling-keys/" + TenantContext.get() + "/" + transactionId
                + (subfolder.isEmpty() ? "" : "/" + subfolder);

        JumblingKeyExportBatch batch = new JumblingKeyExportBatch();
        batch.setRun(run);
        batch.setMasterKey(masterKey);
        batch.setDestinationSubfolder(request.destinationSubfolder());
        batch.setGeneratedBy(actorUsername);

        List<JumblingKeyGenerateResponse.CopyKeyResult> results = new ArrayList<>();
        for (JumblingKeyGenerateRequest.CopyKeyInput input : request.copies()) {
            JumblingKeyExportCopy copyRecord = new JumblingKeyExportCopy();
            copyRecord.setCopyIndex(input.copyIndex());
            copyRecord.setFilename(input.filename());

            JumblingRunCopy runCopy = copiesByIndex.get(input.copyIndex());
            if (runCopy == null) {
                copyRecord.setSuccess(false);
                copyRecord.setErrorMessage("No generated copy with index " + input.copyIndex() + " on this run");
            } else {
                try {
                    List<AnswerRow> rows = buildAnswerRows(runCopy, ctx, masterAnswerByQuestion);
                    byte[] pdf = AnswerKeyPdfRenderer.render(rows);
                    FileStorageService.StoredFile stored = fileStorageService.storeBytesWithName(
                            pdf, baseDir, input.filename(), REQUIRED_EXTENSION);
                    copyRecord.setStoragePath(stored.relativePath());
                    copyRecord.setSuccess(true);
                } catch (RuntimeException e) {
                    copyRecord.setSuccess(false);
                    copyRecord.setErrorMessage(e.getMessage());
                }
            }

            batch.addCopy(copyRecord);
            results.add(new JumblingKeyGenerateResponse.CopyKeyResult(
                    input.copyIndex(), input.filename(), copyRecord.isSuccess(), copyRecord.getStoragePath(), copyRecord.getErrorMessage()));
        }

        JumblingKeyExportBatch saved = jumblingKeyExportBatchRepository.saveAndFlush(batch);
        return new JumblingKeyGenerateResponse(saved.getId().toString(), results);
    }

    /** For each entry in this copy's question mapping, the master's correct letter for the
     * *original* question tells us which real option is correct; the {@link QuestionMapping.OptionMapping}
     * whose {@code optionInMaster()} equals that letter tells us which slot it now sits in — that
     * slot's {@code optionNumberInCopy()} is this copy's correct answer for the renumbered question. */
    static List<AnswerRow> buildAnswerRows(JumblingRunCopy runCopy, JumblingContextResolver.Context ctx,
                                            Map<String, String> masterAnswerByQuestion) {
        List<QuestionMapping> mapping = JumblingMappingBuilder.build(
                runCopy.getQuestionOrder(), runCopy.getPageOrder(), runCopy.getPageSizes(), ctx, optionOrderByQuestionNumber(runCopy));

        List<AnswerRow> rows = new ArrayList<>(mapping.size());
        for (QuestionMapping entry : mapping) {
            String masterAnswer = masterAnswerByQuestion.get(entry.originalQuestionNumber());
            if (masterAnswer == null) {
                throw new IllegalStateException("No master answer on file for question " + entry.originalQuestionNumber());
            }
            String copyAnswer = entry.options().stream()
                    .filter(o -> o.optionInMaster().equals(masterAnswer))
                    .map(QuestionMapping.OptionMapping::optionNumberInCopy)
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException(
                            "Could not locate option \"" + masterAnswer + "\" for question " + entry.originalQuestionNumber() + " in this copy"));
            rows.add(new AnswerRow(entry.newQuestionNumber(), copyAnswer));
        }
        return rows;
    }

    private static Map<String, List<String>> optionOrderByQuestionNumber(JumblingRunCopy copy) {
        List<String> optionOrder = copy.getOptionOrder();
        if (optionOrder == null || optionOrder.isEmpty()) {
            return null;
        }
        List<String> questionOrder = copy.getQuestionOrder();
        Map<String, List<String>> result = new LinkedHashMap<>();
        for (int i = 0; i < questionOrder.size(); i++) {
            result.put(questionOrder.get(i), List.of(optionOrder.get(i).split(",")));
        }
        return result;
    }

    /** Flattens {@link JumblingContextResolver.Context#questionSlices()} (already in real page/master
     * order) back into one ordered list of distinct question numbers. */
    private List<String> orderedQuestionNumbers(JumblingContextResolver.Context ctx) {
        List<String> result = new ArrayList<>();
        for (List<String> slice : ctx.questionSlices()) {
            result.addAll(slice);
        }
        return result;
    }

    private List<ParsedEntry> parseCsv(MultipartFile file) {
        String content;
        try {
            content = new String(file.getBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read uploaded file", e);
        }

        List<String> lines = content.lines().filter(line -> !line.isBlank()).toList();
        if (lines.isEmpty()) {
            throw new IllegalArgumentException("Uploaded file is empty");
        }

        List<ParsedEntry> entries = new ArrayList<>();
        // First non-blank line is the header ("Question Number,Correct Answer") — skip it.
        for (int i = 1; i < lines.size(); i++) {
            String line = lines.get(i);
            int comma = line.indexOf(',');
            if (comma < 0) {
                throw new IllegalArgumentException("Malformed row " + (i + 1) + ": \"" + line + "\"");
            }
            String questionNumber = line.substring(0, comma).trim();
            String answer = line.substring(comma + 1).trim().toUpperCase(java.util.Locale.ROOT);
            if (questionNumber.isEmpty()) {
                throw new IllegalArgumentException("Row " + (i + 1) + " is missing a question number");
            }
            entries.add(new ParsedEntry(questionNumber, answer));
        }
        return entries;
    }

    private record ParsedEntry(String questionNumber, String correctAnswer) {
    }

    record AnswerRow(String questionNumber, String correctAnswer) {
    }
}
