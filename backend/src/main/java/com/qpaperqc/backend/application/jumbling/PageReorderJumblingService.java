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
 * Jumbling Logic 1 — "User Defined Reordering of Pages". Only content pages (not covers/rough
 * work) are reordered. Given content-page count {@code N} and a user-entered sequence {@code S}
 * (1–6 distinct positions in {@code [1,N]}):
 * <pre>
 * perm     = S ++ (positions in [1,N] not in S, ascending)
 * Copy 1   = perm
 * Copy m[i] = Copy(m-1)[perm[i]]   for m &gt; 1, i = 1..N
 * </pre>
 * i.e. the same perm is re-applied to the *previous* copy, never re-applied to the master — chained,
 * not repeated. Verified against a real 4-copy worked example before this was implemented. {@code S}
 * itself is the whole "seed" for this logic: fully deterministic, nothing else needs to be persisted
 * for reproducibility.
 *
 * <p>Output for now is page-order + question-renumbering data only — real IDML re-assembly per copy
 * is a deliberately separate, later step. Reading back an already-generated run (of this or any
 * other logic) is handled by {@link JumblingQueryService}, not here — that path is logic-agnostic.
 */
@Service
public class PageReorderJumblingService {

    public static final String LOGIC_TYPE = "USER_DEFINED_PAGE_REORDER";

    private final JumblingContextResolver contextResolver;
    private final JumblingRunRepository jumblingRunRepository;

    public PageReorderJumblingService(JumblingContextResolver contextResolver,
                                       JumblingRunRepository jumblingRunRepository) {
        this.contextResolver = contextResolver;
        this.jumblingRunRepository = jumblingRunRepository;
    }

    @Transactional
    public JumblingResponse generate(String transactionId, List<Integer> positions, int copyCount, String actorUsername) {
        JumblingContextResolver.Context ctx = contextResolver.resolveForGenerate(transactionId);

        List<List<Integer>> pageOrders = PageReorderAlgorithm.generatePageOrders(positions, ctx.contentPages(), copyCount, ctx.lastPageMovable());

        JumblingRun run = new JumblingRun();
        run.setTransactionId(transactionId);
        run.setLogicType(LOGIC_TYPE);
        run.setPositionSequence(positions.stream().map(String::valueOf).collect(Collectors.joining(",")));
        run.setCopyCount(copyCount);
        run.setGeneratedBy(actorUsername);

        List<JumblingCopyResponse> copyResponses = new ArrayList<>();
        for (int m = 0; m < copyCount; m++) {
            List<Integer> pageOrder = pageOrders.get(m);
            List<String> questionOrder = new ArrayList<>();
            for (int pageNumber : pageOrder) {
                questionOrder.addAll(ctx.questionSlices().get(pageNumber - 1));
            }

            JumblingRunCopy copy = new JumblingRunCopy();
            copy.setCopyIndex(m + 1);
            copy.setPageOrder(pageOrder);
            copy.setQuestionOrder(questionOrder);
            run.addCopy(copy);

            copyResponses.add(new JumblingCopyResponse(m + 1, pageOrder,
                    JumblingMappingBuilder.build(questionOrder, pageOrder, ctx, null)));
        }

        jumblingRunRepository.saveAndFlush(run);

        return new JumblingResponse(transactionId, LOGIC_TYPE, positions, List.of(), List.of(), copyResponses, null, null);
    }
}
