package de.augmentia.qoc.host.security;

import de.augmentia.oc.engine.core.model.Principal;

/**
 * Request-scoped holder of the authenticated principal, ported from the
 * Quarkus {@code PrincipalContext}. Defaults to the local admin because the
 * Spring host runs without a security integration until Phase 8 completes.
 */
public class PrincipalContext {

    private final ThreadLocal<Principal> principal = new ThreadLocal<>();

    public void set(Principal value) {
        principal.set(value == null ? Principal.anonymous() : value);
    }

    public Principal get() {
        Principal value = principal.get();
        return value == null ? Principal.localAdmin() : value;
    }

    public void clear() {
        principal.remove();
    }
}
