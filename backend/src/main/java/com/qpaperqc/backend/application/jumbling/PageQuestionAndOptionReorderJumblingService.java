package com.qpaperqc.backend.application.jumbling;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingRun;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingRunCopy;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.JumblingRunRepository;
import com.qpaperqc.backend.web.dto.JumblingCopyResponse;
import com.qpaperqc.backend.web.dto.JumblingResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Jumbling Logic 3 — "User Defined Reordering of Pages and Questions within Pages and Options".
 * Pages and within-page questions reorder exactly as in {@link PageAndQuestionReorderJumblingService}
 * (shared via {@link PageAndQuestionOrdering}); additionally, every question's own options reorder
 * too, via a third, independently-chained permutation over option **letters** (not numbers) built
 * from a third user-entered sequence {@code U} (1–6 distinct letters, each a member of the widest
 * option-label set found in the manuscript, {@link JumblingContextResolver.Context#maxOptionLabels}):
 * <pre>
 * perm = U ++ (letters in maxOptionLabels not in U, in maxOptionLabels' own order)
 * Copy 1 option order = perm
 * Copy m option order = perm applied to Copy (m-1)'s option order   (chained, same as pages/questions)
 * </pre>
 * This one shared per-copy letter-order is applied to every question, filtered down
 * ({@link PageReorderAlgorithm#filterToPresent}) to whichever letters that specific question
 * actually has (a question with fewer options than {@code maxOptionLabels} simply drops the letters
 * it doesn't have — the same rule already used for Logic 2's short last page, generalized).
 */
@Service
public class PageQuestionAndOptionReorderJumblingService {

    public static final String LOGIC_TYPE = "USER_DEFINED_PAGE_QUESTION_AND_OPTION_REORDER";

    private final JumblingContextResolver contextResolver;
    private final JumblingRunRepository jumblingRunRepository;

    public PageQuestionAndOptionReorderJumblingService(JumblingContextResolver contextResolver,
                                                         JumblingRunRepository jumblingRunRepository) {
        this.contextResolver = contextResolver;
        this.jumblingRunRepository = jumblingRunRepository;
    }

    @Transactional
    public JumblingResponse generate(String transactionId, List<Integer> pagePositions, List<Integer> questionPositions,
                                      List<String> optionPositions, int copyCount, String actorUsername) {
        JumblingContextResolver.Context ctx = contextResolver.resolveForGenerate(transactionId);

        PageAndQuestionOrdering.Result ordering = PageAndQuestionOrdering.compute(pagePositions, questionPositions, copyCount, ctx);

        List<String> maxOptionLabels = ctx.maxOptionLabels();
        List<List<String>> optionOrders = PageReorderAlgorithm.generateOrders(
                optionPositions, maxOptionLabels, copyCount, "option", "option(s) on this question");

        JumblingRun run = new JumblingRun();
        run.setTransactionId(transactionId);
        run.setLogicType(LOGIC_TYPE);
        run.setPositionSequence(joinInts(pagePositions));
        run.setQuestionPositionSequence(joinInts(questionPositions));
        run.setOptionPositionSequence(String.join(",", optionPositions));
        run.setCopyCount(copyCount);
        run.setGeneratedBy(actorUsername);

        List<JumblingCopyResponse> copyResponses = new ArrayList<>();
        for (int m = 0; m < copyCount; m++) {
            List<Integer> pageOrder = ordering.pageOrders().get(m);
            List<String> questionOrder = ordering.questionOrders().get(m);
            List<String> copyOptionOrder = optionOrders.get(m);

            Map<String, List<String>> optionOrderByQuestionNumber = new LinkedHashMap<>();
            List<String> optionOrderEntries = new ArrayList<>(questionOrder.size());
            for (String questionNumber : questionOrder) {
                List<String> questionOwnLabels = ctx.optionLabelsByQuestionNumber().getOrDefault(questionNumber, List.of());
                // A question with a pinned option ("All of the above"…) keeps its options as they are.
                List<String> newOrder = ctx.optionsKeptInPlace().contains(questionNumber)
                        ? questionOwnLabels
                        : PageReorderAlgorithm.filterToPresent(copyOptionOrder, questionOwnLabels);
                optionOrderByQuestionNumber.put(questionNumber, newOrder);
                optionOrderEntries.add(String.join(",", newOrder));
            }

            JumblingRunCopy copy = new JumblingRunCopy();
            copy.setCopyIndex(m + 1);
            copy.setPageOrder(pageOrder);
            copy.setQuestionOrder(questionOrder);
            copy.setOptionOrder(optionOrderEntries);
            run.addCopy(copy);

            copyResponses.add(new JumblingCopyResponse(m + 1, pageOrder,
                    JumblingMappingBuilder.build(questionOrder, pageOrder, ctx, optionOrderByQuestionNumber)));
        }

        jumblingRunRepository.saveAndFlush(run);

        return new JumblingResponse(transactionId, LOGIC_TYPE, pagePositions, questionPositions, optionPositions, copyResponses,
                null, null, ctx.optionsKeptInPlaceInOrder());
    }

    private String joinInts(List<Integer> values) {
        return values.stream().map(String::valueOf).collect(Collectors.joining(","));
    }
}
