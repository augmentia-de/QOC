package de.augmentia.oc.engine.runtime.claim;

import de.augmentia.oc.engine.core.model.Claim;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.port.runtime.Clock;
import de.augmentia.oc.engine.core.port.store.ClaimStore;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Keeps a durable execution claim fresh while a long-running prompt or
 * workflow executes. Renewal failure means another process owns the claim;
 * the owner is interrupted and the registered loss callback runs.
 */
public final class ClaimLease implements AutoCloseable {

    public static final Duration RENEW_INTERVAL = Duration.ofMinutes(5);

    private final ClaimStore claims;
    private final SessionId session;
    private final Clock clock;
    private final Thread owner;
    private final Runnable onLost;
    private final AtomicReference<Instant> claimedAt = new AtomicReference<>();
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final Thread heartbeat;

    public ClaimLease(ClaimStore claims, Claim claim, Clock clock, Runnable onLost) {
        this(claims, claim, clock, Thread.currentThread(), onLost);
    }

    public ClaimLease(ClaimStore claims, Claim claim, Clock clock, Thread owner, Runnable onLost) {
        if (claims == null || claim == null || clock == null) {
            throw new IllegalArgumentException("claims, claim and clock must not be null");
        }
        this.claims = claims;
        this.session = claim.sessionId();
        this.clock = clock;
        this.owner = owner;
        this.onLost = onLost == null ? () -> {} : onLost;
        this.claimedAt.set(claim.claimedAt());
        this.heartbeat = Thread.ofVirtual().name("claim-heartbeat-" + session.value()).start(this::loop);
    }

    private void loop() {
        while (!closed.get() && !Thread.currentThread().isInterrupted()) {
            try {
                Thread.sleep(RENEW_INTERVAL.toMillis());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            if (closed.get()) return;
            Instant current = claimedAt.get();
            Instant renewed = clock.now();
            try {
                if (!claims.renew(session, current, renewed)) {
                    lose();
                    return;
                }
                claimedAt.set(renewed);
            } catch (RuntimeException e) {
                lose();
                return;
            }
        }
    }

    private void lose() {
        if (owner != null) owner.interrupt();
        try {
            onLost.run();
        } catch (RuntimeException ignored) {
            // Loss handling must not crash the heartbeat thread.
        }
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        heartbeat.interrupt();
        claims.releaseIfClaimedAt(session, claimedAt.get());
    }
}
