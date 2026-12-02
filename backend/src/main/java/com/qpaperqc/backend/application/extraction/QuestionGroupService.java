package com.qpaperqc.backend.application.extraction;

import com.qpaperqc.backend.application.TransactionLogService;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestionGroup;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractionRecord;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ExtractionRecordRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.MasterContentBatchRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * Human review of question groups (design spec §9.2 — groups are AI-suggested, human-confirmed).
 * The reviewer sends the complete set of groups they want; it replaces whatever extraction (or a
 * previous edit) produced, in one transaction, so the editor never has to reconcile partial edits.
 *
 * <p>A group is given as a range of question numbers ("41" to "44") plus the languages it covers —
 * the languages its texts are given in (both, for a bilingual passage; one, for a passage in a
 * single-language section). The range applies only to questions in those languages, since a paper
 * may reuse the same numbers in alternative language sections (a Hindi poem at Q41–44 and an
 * English poem at Q41–45). Groups are renumbered G1, G2, … in paper order.
 */
@Service
public class QuestionGroupService {

    /** One group as the reviewer wants it. {@code sourceGroupNumber} names the existing group it
     * was edited from (null for a new one), so its page number and cropped figure carry over. */
    public record GroupEdit(Integer sourceGroupNumber, String kind, String fromQuestion, String toQuestion,
                            List<LanguageText> texts) {
    }

    public record LanguageText(String language, String heading, String passageText) {
    }

    private final ExtractionRecordRepository extractionRecordRepository;
    private final MasterContentBatchRepository masterContentBatchRepository;
    private final QuestionExtractionService questionExtractionService;
    private final TransactionLogService transactionLogService;

    public QuestionGroupService(ExtractionRecordRepository extractionRecordRepository,
                                MasterContentBatchRepository masterContentBatchRepository,
                                QuestionExtractionService questionExtractionService,
                                TransactionLogService transactionLogService) {
        this.extractionRecordRepository = extractionRecordRepository;
        this.masterContentBatchRepository = masterContentBatchRepository;
        this.questionExtractionService = questionExtractionService;
        this.transactionLogService = transactionLogService;
    }

    @Transactional
    public ExtractionRecord replaceGroups(String transactionId, List<GroupEdit> edits, String actorUsername) {
        ExtractionRecord record = questionExtractionService.getLatestExtractionRecord(transactionId);
        if (record == null) {
            throw new NoSuchElementException("No extracted questions for " + transactionId);
        }
        // Master Content is a snapshot taken at transfer time — an edit after it would silently
        // never reach typesetting or jumbling.
        if (masterContentBatchRepository.findTopByTransactionIdOrderByTransferredAtDesc(transactionId).isPresent()) {
            throw new IllegalStateException(
                    "Question groups can't be changed after this manuscript has been transferred to Master Content.");
        }

        List<List<ExtractedQuestion>> scopes = new ArrayList<>();
        List<int[]> ranges = new ArrayList<>();
        for (GroupEdit edit : edits) {
            List<ExtractedQuestion> scope = questionsInLanguages(record, edit);
            scopes.add(scope);
            ranges.add(validate(edit, scope));
        }
        requireNoOverlap(edits, scopes, ranges);

        Map<String, Object> before = snapshot(record);

        // Renumber by range start; remember what each old group held so page/figure carry over.
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < edits.size(); i++) {
            order.add(i);
        }
        order.sort(Comparator.comparingInt(i -> scopes.get(i).get(ranges.get(i)[0]).getSequenceIndex()));

        Map<String, ExtractedQuestionGroup> oldByNumberAndLanguage = new HashMap<>();
        for (ExtractedQuestionGroup old : record.getGroups()) {
            oldByNumberAndLanguage.put(old.getGroupNumber() + "|" + old.getLanguage(), old);
        }
        record.getGroups().clear();
        for (ExtractedQuestion question : record.getQuestions()) {
            question.setGroupNumber(null);
        }

        int groupNumber = 0;
        for (int i : order) {
            groupNumber++;
            GroupEdit edit = edits.get(i);
            int[] range = ranges.get(i);
            for (ExtractedQuestion question : scopes.get(i).subList(range[0], range[1] + 1)) {
                question.setGroupNumber(groupNumber);
            }
            for (LanguageText text : edit.texts()) {
                ExtractedQuestionGroup old = edit.sourceGroupNumber() == null ? null
                        : oldByNumberAndLanguage.get(edit.sourceGroupNumber() + "|" + text.language());
                ExtractedQuestionGroup group = new ExtractedQuestionGroup();
                group.setGroupNumber(groupNumber);
                group.setLanguage(text.language());
                group.setKind(edit.kind());
                group.setHeading(blankToNull(text.heading()));
                group.setPassageText(!ExtractedQuestionGroup.KIND_FIGURE.equals(edit.kind())
                        ? blankToNull(text.passageText()) : null);
                if (old != null) {
                    group.setPageNumber(old.getPageNumber());
                    group.setImagePath(old.getImagePath());
                }
                record.addGroup(group);
            }
        }

        ExtractionRecord saved = extractionRecordRepository.save(record);
        transactionLogService.record("QuestionGroups", record.getId(), "EDIT", before, snapshot(saved), actorUsername);
        return questionExtractionService.getLatestExtractionRecord(transactionId);
    }

    /** The paper's questions in the group's languages, in paper order. */
    private List<ExtractedQuestion> questionsInLanguages(ExtractionRecord record, GroupEdit edit) {
        java.util.Set<String> languages = new java.util.HashSet<>();
        if (edit.texts() != null) {
            edit.texts().forEach(t -> languages.add(t.language() == null ? "" : t.language().toUpperCase()));
        }
        return record.getQuestions().stream()
                .filter(q -> languages.contains(q.getLanguage() == null ? "" : q.getLanguage().toUpperCase()))
                .toList();
    }

    /**
     * Returns the [first, last] index (inclusive) within {@code scope}: from the first question
     * numbered {@code fromQuestion} to the last question numbered {@code toQuestion} after it —
     * position-based, so repeated numbers elsewhere in the paper don't matter.
     */
    private int[] validate(GroupEdit edit, List<ExtractedQuestion> scope) {
        if (!ExtractedQuestionGroup.KIND_PASSAGE.equals(edit.kind()) && !ExtractedQuestionGroup.KIND_FIGURE.equals(edit.kind())
                && !ExtractedQuestionGroup.KIND_SECTION.equals(edit.kind())) {
            throw new IllegalArgumentException("Group type must be PASSAGE, FIGURE or SECTION.");
        }
        if (edit.texts() == null || edit.texts().isEmpty()) {
            throw new IllegalArgumentException("Group " + edit.fromQuestion() + "–" + edit.toQuestion()
                    + " needs its text for at least one language.");
        }
        String fromNumber = trim(edit.fromQuestion());
        String toNumber = trim(edit.toQuestion());
        if (fromNumber.equals(toNumber) || (fromNumber.matches("\\d+") && toNumber.matches("\\d+")
                && Integer.parseInt(toNumber) < Integer.parseInt(fromNumber))) {
            throw new IllegalArgumentException("A group needs at least two questions, and its first question ("
                    + edit.fromQuestion() + ") must come before its last (" + edit.toQuestion() + ").");
        }
        int from = -1;
        for (int i = 0; i < scope.size(); i++) {
            if (scope.get(i).getQuestionNumber().trim().equals(fromNumber)) {
                from = i;
                break;
            }
        }
        int to = -1;
        if (from >= 0) {
            // The run of the group continues until the last copy of toNumber before the numbers
            // restart (a later section reusing the same numbers is a different group).
            for (int i = from; i < scope.size(); i++) {
                if (scope.get(i).getQuestionNumber().trim().equals(toNumber)) {
                    to = i;
                } else if (to >= 0) {
                    break;
                }
            }
        }
        if (from < 0 || to < 0) {
            throw new IllegalArgumentException("Question " + (from < 0 ? edit.fromQuestion() : edit.toQuestion())
                    + " was not found in this group's language(s).");
        }
        if (ExtractedQuestionGroup.KIND_PASSAGE.equals(edit.kind())
                && edit.texts().stream().allMatch(t -> blankToNull(t.passageText()) == null)) {
            throw new IllegalArgumentException("Passage group " + edit.fromQuestion() + "–" + edit.toQuestion()
                    + " has no passage text.");
        }
        return new int[] {from, to};
    }

    /** Two groups overlap only if they share a question — groups in different languages never do. */
    private void requireNoOverlap(List<GroupEdit> edits, List<List<ExtractedQuestion>> scopes, List<int[]> ranges) {
        List<java.util.Set<ExtractedQuestion>> members = new ArrayList<>();
        for (int i = 0; i < scopes.size(); i++) {
            java.util.Set<ExtractedQuestion> set = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
            set.addAll(scopes.get(i).subList(ranges.get(i)[0], ranges.get(i)[1] + 1));
            members.add(set);
        }
        for (int i = 0; i < members.size(); i++) {
            for (int j = i + 1; j < members.size(); j++) {
                if (members.get(i).stream().anyMatch(members.get(j)::contains)) {
                    throw new IllegalArgumentException("Groups " + label(edits.get(i)) + " and " + label(edits.get(j))
                            + " overlap — a question can belong to only one group.");
                }
            }
        }
    }

    private Map<String, Object> snapshot(ExtractionRecord record) {
        Map<Integer, List<String>> questionsByGroup = new LinkedHashMap<>();
        for (ExtractedQuestion question : record.getQuestions()) {
            if (question.getGroupNumber() != null) {
                List<String> numbers = questionsByGroup.computeIfAbsent(question.getGroupNumber(), k -> new ArrayList<>());
                if (!numbers.contains(question.getQuestionNumber())) {
                    numbers.add(question.getQuestionNumber());
                }
            }
        }
        Map<String, Object> groups = new LinkedHashMap<>();
        for (ExtractedQuestionGroup group : record.getGroups()) {
            groups.putIfAbsent("G" + group.getGroupNumber(), Map.of(
                    "kind", group.getKind(),
                    "questions", questionsByGroup.getOrDefault(group.getGroupNumber(), List.of())));
        }
        return Map.of("groups", groups);
    }

    private static String label(GroupEdit edit) {
        return edit.fromQuestion() + "–" + edit.toQuestion();
    }

    private static String trim(String value) {
        return value == null ? null : value.trim();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
