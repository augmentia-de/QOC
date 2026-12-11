package de.augmentia.oc.engine.core.contract.permission;
import de.augmentia.oc.engine.core.error.*;

/**
 * Decides whether a tool invocation may proceed.
 *
 * <p>The engine itself ships no policy: embedded use defaults to
 * {@link #allowAll()}, while the Quarkus host wires the real rule- and
 * approval-based gate. Hosts that cannot evaluate permissions should use
 * {@link #denyAll()} instead of silently allowing everything.</p>
 */
public interface PermissionGate {
    /**
     * @throws PermissionDenied model-facing rejection
     * @throws Aborted          deliberate stop, model sees nothing
     */
    void assertAllowed(PermissionRequest request);

    /** Gate that allows every request. */
    static PermissionGate allowAll() {
        return request -> { };
    }

    /** Fail-closed gate that denies every request. */
    static PermissionGate denyAll() {
        return request -> {
            throw new PermissionDenied(request);
        };
    }
}