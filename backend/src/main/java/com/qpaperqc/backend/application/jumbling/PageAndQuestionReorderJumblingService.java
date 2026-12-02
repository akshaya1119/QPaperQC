package com.qpaperqc.backend.application.jumbling;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingRun;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingRunCopy;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.JumblingRunRepository;
import com.qpaperqc.backend.web.dto.JumblingCopyResponse;
import com.qpaperqc.backend.web.dto.JumblingResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Jumbling Logic 2 — "User Defined Reordering of Pages and Questions within Pages". Pages reorder exactly as in
 * {@link PageReorderJumblingService}; additionally, *within* each (already-reordered) page, the
 * questions reorder too, via a second, independently-chained permutation built from a second
 * user-entered sequence {@code T} (1–6 distinct positions in {@code [1, questionsPerPage]}):
 * <pre>
 * perm = T ++ (positions in [1,questionsPerPage] not in T, ascending)
 * Copy 1 within-page order = perm
 * Copy m within-page order = perm applied to Copy (m-1)'s within-page order   (chained, same as pages)
 * </pre>
 * This one shared per-copy permutation is applied to every page's own question slice. A page with
 * fewer real questions than {@code questionsPerPage} (only possible on the last content page) uses
 * {@code perm} filtered down to values {@code <= that page's question count} (still a valid
 * permutation of that smaller range) — {@link PageReorderAlgorithm#applyPermutationToSlice} does
 * this filtering; every other, full-sized page uses {@code T} exactly as entered.
 */
@Service
public class PageAndQuestionReorderJumblingService {

    public static final String LOGIC_TYPE = "USER_DEFINED_PAGE_AND_QUESTION_REORDER";

    private final JumblingContextResolver contextResolver;
    private final JumblingRunRepository jumblingRunRepository;

    public PageAndQuestionReorderJumblingService(JumblingContextResolver contextResolver,
                                                  JumblingRunRepository jumblingRunRepository) {
        this.contextResolver = contextResolver;
        this.jumblingRunRepository = jumblingRunRepository;
    }

    @Transactional
    public JumblingResponse generate(String transactionId, List<Integer> pagePositions, List<Integer> questionPositions,
                                      int copyCount, String actorUsername) {
        JumblingContextResolver.Context ctx = contextResolver.resolveForGenerate(transactionId);

        PageAndQuestionOrdering.Result ordering = PageAndQuestionOrdering.compute(
                pagePositions, questionPositions, copyCount, ctx);

        JumblingRun run = new JumblingRun();
        run.setTransactionId(transactionId);
        run.setLogicType(LOGIC_TYPE);
        run.setPositionSequence(pagePositions.stream().map(String::valueOf).collect(Collectors.joining(",")));
        run.setQuestionPositionSequence(questionPositions.stream().map(String::valueOf).collect(Collectors.joining(",")));
        run.setCopyCount(copyCount);
        run.setGeneratedBy(actorUsername);

        List<JumblingCopyResponse> copyResponses = new ArrayList<>();
        for (int m = 0; m < copyCount; m++) {
            List<Integer> pageOrder = ordering.pageOrders().get(m);
            List<String> questionOrder = ordering.questionOrders().get(m);

            JumblingRunCopy copy = new JumblingRunCopy();
            copy.setCopyIndex(m + 1);
            copy.setPageOrder(pageOrder);
            copy.setQuestionOrder(questionOrder);
            run.addCopy(copy);

            copyResponses.add(new JumblingCopyResponse(m + 1, pageOrder,
                    JumblingMappingBuilder.build(questionOrder, pageOrder, ctx, null)));
        }

        jumblingRunRepository.saveAndFlush(run);

        return new JumblingResponse(transactionId, LOGIC_TYPE, pagePositions, questionPositions, List.of(), copyResponses, null, null);
    }
}
