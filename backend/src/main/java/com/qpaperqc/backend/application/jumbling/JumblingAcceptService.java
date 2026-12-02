package com.qpaperqc.backend.application.jumbling;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingRun;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.JumblingRunRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.NoSuchElementException;

/**
 * Accept is a simple confirmation checkpoint — same Administrator/Operator roles as Generate, no
 * separate approval gate. Always applies to whatever is currently the latest run (same "latest
 * wins" convention as everything else in Jumbling); re-accepting an already-accepted run is allowed
 * and just refreshes who/when, since it's a confirmation, not a one-shot lock.
 */
@Service
public class JumblingAcceptService {

    private final JumblingRunRepository jumblingRunRepository;

    public JumblingAcceptService(JumblingRunRepository jumblingRunRepository) {
        this.jumblingRunRepository = jumblingRunRepository;
    }

    @Transactional
    public void accept(String transactionId, String actorUsername) {
        JumblingRun run = jumblingRunRepository.findTopByTransactionIdOrderByGeneratedAtDesc(transactionId)
                .orElseThrow(() -> new NoSuchElementException("No jumbling run found for " + transactionId));
        run.setAcceptedBy(actorUsername);
        run.setAcceptedAt(OffsetDateTime.now());
        jumblingRunRepository.saveAndFlush(run);
    }
}
