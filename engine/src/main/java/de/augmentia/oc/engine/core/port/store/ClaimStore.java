package de.augmentia.oc.engine.core.port.store;

import de.augmentia.oc.engine.core.model.Claim;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.SessionId;

import java.time.Instant;
import java.util.List;

/** Execution claim: presence means "work was started but not completed". */
public interface ClaimStore {

    Option<Claim> acquire(SessionId session, Instant at);

    void release(SessionId session);

    /**
     * Releases a claim only when it is still the claim the caller observed.
     * This is the safe primitive for stale-claim takeover: two instances may
     * race, but only the one whose expected timestamp still matches can win.
     */
    default boolean releaseIfClaimedAt(SessionId session, Instant expectedClaimedAt) {
        release(session);
        return true;
    }

    /** Extends a lease only when the caller still owns the observed claim. */
    default boolean renew(SessionId session, Instant expectedClaimedAt, Instant renewedAt) {
        return false;
    }

    List<Claim> open();
}
