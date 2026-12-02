package com.qpaperqc.backend.application;

import com.qpaperqc.backend.infrastructure.tenant.TenantContext;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Who has a manuscript's QC open — one person at a time across Paper QC and Question QC.
 *
 * The open screen renews its hold every half minute; a hold not renewed for {@link #EXPIRY}
 * (screen closed, browser gone, signed out) lapses on its own. Kept in memory: after a restart
 * each open screen simply takes its hold again on its next renewal.
 */
@Service
public class QcLockService {

    static final Duration EXPIRY = Duration.ofSeconds(90);

    /** Who holds a manuscript, on which screen, since when. */
    public record Holder(String username, String screen, Instant since, Instant renewedAt) {
    }

    /** {@code held}: the caller now holds it; otherwise {@code holder} is who does. */
    public record Result(boolean held, Holder holder) {
    }

    private final Map<String, Holder> holders = new ConcurrentHashMap<>();
    private final Clock clock;

    public QcLockService() {
        this(Clock.systemUTC());
    }

    QcLockService(Clock clock) {
        this.clock = clock;
    }

    /** Takes or renews the hold. Someone else's live hold wins unless {@code takeOver}. */
    public synchronized Result acquire(String transactionId, String username, String screen, boolean takeOver) {
        Instant now = clock.instant();
        String key = key(transactionId);
        Holder current = live(key, now).orElse(null);
        if (current != null && !current.username().equals(username) && !takeOver) {
            return new Result(false, current);
        }
        Instant since = current != null && current.username().equals(username) && current.screen().equals(screen)
                ? current.since() : now;
        Holder mine = new Holder(username, screen, since, now);
        holders.put(key, mine);
        return new Result(true, mine);
    }

    /** Lets go — only of the caller's own hold. */
    public synchronized void release(String transactionId, String username) {
        holders.computeIfPresent(key(transactionId), (k, h) -> h.username().equals(username) ? null : h);
    }

    /** The live hold on a manuscript, if any. */
    public Optional<Holder> holder(String transactionId) {
        return live(key(transactionId), clock.instant());
    }

    /** For a change to a manuscript's questions or errors: refused (409) while someone else has it open. */
    public void requireNotHeldByOther(String transactionId, String username) {
        holder(transactionId)
                .filter(h -> !h.username().equals(username))
                .ifPresent(h -> {
                    throw new IllegalStateException(h.username() + " has this manuscript open in " + h.screen()
                            + " — only one person can work on a manuscript's QC at a time.");
                });
    }

    private Optional<Holder> live(String key, Instant now) {
        Holder h = holders.get(key);
        if (h == null) {
            return Optional.empty();
        }
        if (h.renewedAt().plus(EXPIRY).isBefore(now)) {
            holders.remove(key, h);
            return Optional.empty();
        }
        return Optional.of(h);
    }

    /** Per tenant: two customers' manuscripts never share a hold. */
    private static String key(String transactionId) {
        return TenantContext.get() + "/" + transactionId;
    }
}
