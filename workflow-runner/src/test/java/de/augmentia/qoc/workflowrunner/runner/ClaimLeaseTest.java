package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.oc.engine.adapter.memory.InMemoryClaimStore;
import de.augmentia.oc.engine.adapter.memory.RuntimeState;
import de.augmentia.oc.engine.core.model.Claim;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.adapter.time.SystemClock;
import de.augmentia.oc.engine.runtime.claim.ClaimLease;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClaimLeaseTest {

    @Test
    void closeReleasesOnlyTheObservedClaim() {
        InMemoryClaimStore claims = new InMemoryClaimStore(new RuntimeState());
        SessionId session = SessionId.create();
        Instant at = Instant.parse("2026-12-06T00:00:00Z");
        Claim claim = claims.acquire(session, at).orElseThrow();

        ClaimLease lease = new ClaimLease(claims, claim, new SystemClock(), () -> {});
        assertTrue(claims.open().size() == 1);
        lease.close();

        assertTrue(claims.open().isEmpty());
        assertFalse(claims.releaseIfClaimedAt(session, at));
    }
}
