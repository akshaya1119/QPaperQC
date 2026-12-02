package com.qpaperqc.backend.application;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.PageCountMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.PageCountMasterRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

@Service
public class PageCountMasterService {

    private final PageCountMasterRepository repository;
    private final TransactionLogService transactionLogService;

    @PersistenceContext(unitName = "tenant")
    private EntityManager entityManager;

    public PageCountMasterService(PageCountMasterRepository repository, TransactionLogService transactionLogService) {
        this.repository = repository;
        this.transactionLogService = transactionLogService;
    }

    public List<PageCountMaster> list() {
        return repository.findAll().stream()
                .sorted(Comparator.comparing(PageCountMaster::getNumberOfQuestions)
                        .thenComparing(PageCountMaster::getPaperType))
                .toList();
    }

    public PageCountMaster get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new NoSuchElementException("Page count not found: " + id));
    }

    @Transactional
    public PageCountMaster create(Integer numberOfQuestions, String paperType, Integer expectedPages,
                                   Integer questionsPerPage, String templateFilePathOneRow,
                                   String templateFilePathTwoRow, String pagePattern, String actorUsername) {
        requireValidPaperType(paperType);
        requireUniqueKey(numberOfQuestions, paperType, null);

        PageCountMaster pageCount = new PageCountMaster();
        pageCount.setNumberOfQuestions(numberOfQuestions);
        pageCount.setPaperType(paperType);
        pageCount.setExpectedPages(expectedPages);
        pageCount.setQuestionsPerPage(questionsPerPage);
        pageCount.setTemplateFilePathOneRow(templateFilePathOneRow);
        pageCount.setTemplateFilePathTwoRow(templateFilePathTwoRow);
        pageCount.setPagePattern(normalizePagePattern(pagePattern, numberOfQuestions, expectedPages));
        pageCount.setUpdatedAt(OffsetDateTime.now());

        // created_at is DB-generated (not insertable), so saveAndFlush() + refresh() forces a
        // real re-read of the row rather than returning the in-memory entity with a null value.
        PageCountMaster saved = repository.saveAndFlush(pageCount);
        entityManager.refresh(saved);

        transactionLogService.record("PageCount", saved.getId(), "ADD", null, snapshot(saved), actorUsername);
        return saved;
    }

    @Transactional
    public PageCountMaster update(UUID id, Integer numberOfQuestions, String paperType, Integer expectedPages,
                                   Integer questionsPerPage, String templateFilePathOneRow,
                                   String templateFilePathTwoRow, String pagePattern, String actorUsername) {
        PageCountMaster pageCount = get(id);
        requireValidPaperType(paperType);
        requireUniqueKey(numberOfQuestions, paperType, id);
        Map<String, Object> before = snapshot(pageCount);

        pageCount.setNumberOfQuestions(numberOfQuestions);
        pageCount.setPaperType(paperType);
        pageCount.setExpectedPages(expectedPages);
        pageCount.setQuestionsPerPage(questionsPerPage);
        pageCount.setTemplateFilePathOneRow(templateFilePathOneRow);
        pageCount.setTemplateFilePathTwoRow(templateFilePathTwoRow);
        pageCount.setPagePattern(normalizePagePattern(pagePattern, numberOfQuestions, expectedPages));
        pageCount.setUpdatedAt(OffsetDateTime.now());

        PageCountMaster saved = repository.save(pageCount);

        transactionLogService.record("PageCount", saved.getId(), "EDIT", before, snapshot(saved), actorUsername);
        return saved;
    }

    /**
     * The questions on each content page, page 1 first: numbers separated by commas ("4,4,4,3"), where
     * "15x4" stands for fifteen pages of 4. Stored written out in full ("4,4,…"); blank means none (pages
     * are then filled by height). Every page holds at least one question, the pages add up to the paper's
     * questions, and there are no more of them than Expected Pages (the rest are rough work).
     */
    public static String normalizePagePattern(String pattern, Integer numberOfQuestions, Integer expectedPages) {
        if (pattern == null || pattern.isBlank()) {
            return null;
        }
        java.util.List<Integer> pages = new java.util.ArrayList<>();
        for (String part : pattern.split(",")) {
            String token = part.trim().toLowerCase(java.util.Locale.ROOT).replace("×", "x").replace(" ", "");
            if (token.isEmpty()) {
                continue;
            }
            java.util.regex.Matcher repeat = java.util.regex.Pattern.compile("(\\d+)x(\\d+)").matcher(token);
            if (repeat.matches()) {
                int times = Integer.parseInt(repeat.group(1));
                int perPage = Integer.parseInt(repeat.group(2));
                if (times < 1 || perPage < 1) {
                    throw new IllegalArgumentException("Questions on each page: \"" + part.trim() + "\" must be at least 1x1.");
                }
                for (int i = 0; i < times; i++) {
                    pages.add(perPage);
                }
            } else if (token.matches("\\d+")) {
                int perPage = Integer.parseInt(token);
                if (perPage < 1) {
                    throw new IllegalArgumentException("Questions on each page: every page needs at least 1 question (found 0).");
                }
                pages.add(perPage);
            } else {
                throw new IllegalArgumentException("Questions on each page: \"" + part.trim()
                        + "\" is not a number. Use numbers separated by commas, e.g. 4,4,4,3 — or 15x4 for fifteen pages of 4.");
            }
        }
        if (pages.isEmpty()) {
            return null;
        }
        int total = pages.stream().mapToInt(Integer::intValue).sum();
        if (numberOfQuestions != null && total != numberOfQuestions) {
            throw new IllegalArgumentException("Questions on each page add up to " + total + ", but the paper has "
                    + numberOfQuestions + " questions.");
        }
        if (expectedPages != null && pages.size() > expectedPages) {
            throw new IllegalArgumentException("Questions on each page lists " + pages.size() + " pages, but Expected Pages is "
                    + expectedPages + ".");
        }
        return String.join(",", pages.stream().map(String::valueOf).toList());
    }

    private void requireUniqueKey(Integer numberOfQuestions, String paperType, UUID excludingId) {
        repository.findByNumberOfQuestionsAndPaperType(numberOfQuestions, paperType)
                .filter(existing -> !existing.getId().equals(excludingId))
                .ifPresent(existing -> {
                    throw new IllegalArgumentException(
                            "A Page Count entry already exists for " + numberOfQuestions + " questions / " + paperType);
                });
    }

    private void requireValidPaperType(String paperType) {
        PaperType type;
        try {
            type = PaperType.valueOf(paperType);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unsupported paper type: " + paperType);
        }
        if (type == PaperType.MIXED) {
            throw new IllegalArgumentException("Page Count Master supports Single or Bilingual papers only.");
        }
    }

    private Map<String, Object> snapshot(PageCountMaster pageCount) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("numberOfQuestions", pageCount.getNumberOfQuestions());
        map.put("paperType", pageCount.getPaperType());
        map.put("expectedPages", pageCount.getExpectedPages());
        map.put("questionsPerPage", pageCount.getQuestionsPerPage());
        map.put("templateFilePathOneRow", pageCount.getTemplateFilePathOneRow());
        map.put("templateFilePathTwoRow", pageCount.getTemplateFilePathTwoRow());
        map.put("pagePattern", pageCount.getPagePattern());
        return map;
    }
}
