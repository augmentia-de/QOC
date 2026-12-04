package de.augmentia.oc.engine.core.port.runtime;

import de.augmentia.oc.engine.core.model.SessionId;

/**
 * Small, transport-neutral execution control surface for hosts and external
 * orchestrators.
 *
 * <p>The port only carries lifecycle operations; the actual step execution
 * stays behind the engine's {@code ExecutionRunner}. A host that owns
 * durability can wake, interrupt and inspect sessions without depending on
 * the runtime package.</p>
 */
public interface ExecutionControlPort {

    /**
     * Wakes a session.
     *
     * @param input {@code true} when new input arrived, {@code false} for a
     *              control-only wake
     * @return {@code true} when a new execution started, {@code false} when it
     *         was coalesced into the running one
     */
    boolean wake(SessionId session, boolean input);

    /** @return {@code true} when an execution was active and got interrupted */
    boolean interrupt(SessionId session);

    boolean active(SessionId session);

    /** Stops local executions; durable claims stay for resumption. */
    void shutdown();
}
