package com.qpaperqc.backend.application.jumbling;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingRun;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingRunCopy;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.JumblingRunRepository;
import com.qpaperqc.backend.web.dto.JumblingCopyResponse;
import com.qpaperqc.backend.web.dto.JumblingResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * Reads back the latest jumbling run for a manuscript — logic-agnostic, since once a run's {@code
 * pageOrder}/{@code questionOrder} are persisted, re-hydrating option labels/page numbers for
 * display doesn't depend on which logic produced them, only on what's already stored.
 */
@Service
public class JumblingQueryService {

    private final JumblingRunRepository jumblingRunRepository;
    private final JumblingContextResolver contextResolver;

    public JumblingQueryService(JumblingRunRepository jumblingRunRepository, JumblingContextResolver contextResolver) {
        this.jumblingRunRepository = jumblingRunRepository;
        this.contextResolver = contextResolver;
    }

    @Transactional(readOnly = true)
    public JumblingResponse getLatest(String transactionId) {
        JumblingRun run = jumblingRunRepository.findTopByTransactionIdOrderByGeneratedAtDesc(transactionId)
                .orElseThrow(() -> new NoSuchElementException("No jumbling run found for " + transactionId));

        JumblingContextResolver.Context ctx = contextResolver.resolveForLatest(transactionId);

        boolean excel = ExcelJumblingService.LOGIC_TYPE.equals(run.getLogicType());
        // "As Per Excel" keeps its set names (B,C,D) in the position column, not page numbers.
        List<Integer> positions = excel ? List.of() : parseCsvInts(run.getPositionSequence());
        List<String> setLabels = excel ? parseCsv(run.getPositionSequence()) : List.of();
        List<Integer> questionPositions = parseCsvInts(run.getQuestionPositionSequence());
        List<String> optionPositions = parseCsv(run.getOptionPositionSequence());

        List<JumblingCopyResponse> copyResponses = run.getCopies().stream()
                .sorted(Comparator.comparingInt(JumblingRunCopy::getCopyIndex))
                .map(copy -> new JumblingCopyResponse(copy.getCopyIndex(), List.copyOf(copy.getPageOrder()),
                        JumblingMappingBuilder.build(copy.getQuestionOrder(), copy.getPageOrder(), copy.getPageSizes(), ctx,
                                optionOrderByQuestionNumber(copy)), copy.getTightSpacing()))
                .toList();

        return new JumblingResponse(transactionId, run.getLogicType(), positions, questionPositions, optionPositions,
                copyResponses, run.getAcceptedBy(), run.getAcceptedAt(),
                optionPositions.isEmpty() ? List.of() : excel ? firstPageKeptInPlace(run, ctx) : ctx.optionsKeptInPlaceInOrder(),
                setLabels, List.of());
    }

    /** "As Per Excel" reorders options only on page 1 of each set: the pinned-option questions there. */
    private static List<String> firstPageKeptInPlace(JumblingRun run, JumblingContextResolver.Context ctx) {
        java.util.Set<String> kept = new java.util.LinkedHashSet<>();
        for (JumblingRunCopy copy : run.getCopies()) {
            int firstPage = copy.getPageSizes().isEmpty() ? 0 : copy.getPageSizes().get(0);
            copy.getQuestionOrder().stream().limit(firstPage).filter(ctx.optionsKeptInPlace()::contains).forEach(kept::add);
        }
        return List.copyOf(kept);
    }

    /** Rebuilds {questionNumber -> new option order} from the copy's persisted, index-aligned {@code
     * questionOrder}/{@code optionOrder} — null (falls back to master order) for a run that didn't
     * reorder options (Logic 1/2), where {@code optionOrder} is simply empty. */
    private Map<String, List<String>> optionOrderByQuestionNumber(JumblingRunCopy copy) {
        List<String> optionOrder = copy.getOptionOrder();
        if (optionOrder == null || optionOrder.isEmpty()) {
            return null;
        }
        List<String> questionOrder = copy.getQuestionOrder();
        Map<String, List<String>> result = new LinkedHashMap<>();
        for (int i = 0; i < questionOrder.size(); i++) {
            result.put(questionOrder.get(i), parseCsv(optionOrder.get(i)));
        }
        return result;
    }

    private List<Integer> parseCsvInts(String csv) {
        return parseCsv(csv).stream().map(Integer::parseInt).toList();
    }

    private List<String> parseCsv(String csv) {
        if (csv == null || csv.isBlank()) {
            return List.of();
        }
        return List.of(csv.split(","));
    }
}
