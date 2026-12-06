package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.http.security.AuthMode;
import de.augmentia.oc.engine.http.security.Principal;
import de.augmentia.oc.engine.http.security.PrincipalContext;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SessionAccessGuardTest {

    private static SessionAccessGuard guard(Principal principal) {
        SessionAccessGuard guard = new SessionAccessGuard();
        PrincipalContext context = new PrincipalContext();
        context.set(principal);
        guard.principalContext = context;
        return guard;
    }

    @Test
    void localModeHonoursLegacyUserHeader() {
        SessionAccessGuard guard = guard(new Principal("local", "local", List.of("admin"), List.of(),
                AuthMode.NONE, "local", Map.of()));

        assertEquals("alice", guard.resolveUser("alice"));
        assertEquals("local", guard.resolveUser(null));
    }

    @Test
    void authenticatedModesIgnoreLegacyUserHeader() {
        SessionAccessGuard oidc = guard(new Principal("bob", "bob", List.of(), List.of(),
                AuthMode.OIDC, "oidc", Map.of()));
        assertEquals("bob", oidc.resolveUser("alice"));

        SessionAccessGuard proxy = guard(new Principal("carol", "carol", List.of(), List.of(),
                AuthMode.PROXY, "proxy", Map.of()));
        assertEquals("carol", proxy.resolveUser("alice"));

        SessionAccessGuard basic = guard(Principal.opencode());
        assertEquals("opencode", basic.resolveUser("alice"));
    }
}
