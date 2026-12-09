package de.augmentia.qoc.runtime.spring.feature;

import de.augmentia.oc.engine.core.model.Claim;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.port.runtime.Clock;
import de.augmentia.oc.engine.core.port.store.ClaimStore;
import org.springframework.ai.agent.AttributeKey;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.ai.agent.Feature;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.ai.agent.RunException;
import org.springframework.ai.agent.RunHook;
import org.springframework.ai.agent.RunIdentification;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One claim per session, for the lifetime of a Spring agent run.
 *
 * <p>Mirrors the QOC claim invariant: a claim's presence means "started, not
 * finished". The claim is released on completion, failure and interruption (a
 * resumed run acquires it again). A run that cannot acquire the claim fails
 * instead of running twice.
 * </p>
 */
public final class ClaimFeature implements Feature, RunHook {

    /** The claim held by the current run. */
    public static final AttributeKey<Claim> CLAIM = AttributeKey.of("qoc.claim", Claim.class);

    private final ClaimStore claims;
    private final Clock clock;
    private final Map<RunIdentification, Claim> held = new ConcurrentHashMap<>();

    public ClaimFeature(ClaimStore claims, Clock clock) {
        if (claims == null) throw new IllegalArgumentException("claims must not be null");
        if (clock == null) throw new IllegalArgumentException("clock must not be null");
        this.claims = claims;
        this.clock = clock;
    }

    @Override
    public void install(ExecutionPipeline.Builder pipeline) {
        pipeline.installHook(this);
    }

    @Override
    public void onRunStart(ExecutionContext context) {
        SessionId session = QocRunSessions.of(context.getRunId());
        Claim claim = claims.acquire(session, clock.now()).orElseThrow(() -> new RunException(
                context.getRunId(), new IllegalStateException("session " + session + " is already claimed")));
        held.put(context.getRunId(), claim);
        context.setAttribute(CLAIM, claim);
    }

    @Override
    public void onRunCompletion(Object output, ExecutionContext context) {
        release(context.getRunId());
    }

    @Override
    public void onRunFailure(RunException error, ExecutionContext context) {
        release(context.getRunId());
    }

    @Override
    public void onRunInterruption(InteractionRequiredException interruption, ExecutionContext context) {
        release(context.getRunId());
    }

    private void release(RunIdentification runId) {
        Claim claim = held.remove(runId);
        if (claim != null) {
            claims.releaseIfClaimedAt(claim.sessionId(), claim.claimedAt());
        }
    }
}
