package de.augmentia.qoc.host.http;

import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.model.SessionInfo;
import de.augmentia.oc.engine.core.port.store.SessionReader;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;
import java.util.function.Supplier;

/**
 * Central session/principal access checks, ported from the Quarkus
 * {@code SessionAccessGuard}: admins may access all sessions, regular users
 * only their own. Unknown sessions and malformed ids are left to the handler.
 *
 * <p>The principal comes from a {@link Supplier}; without a security
 * integration the host runs in local mode with a local admin, like the Quarkus
 * no-auth profile.</p>
 */
public final class SessionAccess {

    private final SessionReader sessions;
    private final Supplier<Principal> principal;

    public SessionAccess(SessionReader sessions, Supplier<Principal> principal) {
        if (sessions == null) throw new IllegalArgumentException("sessions must not be null");
        if (principal == null) throw new IllegalArgumentException("principal must not be null");
        this.sessions = sessions;
        this.principal = principal;
    }

    /** The current principal, never {@code null}. */
    public Principal currentPrincipal() {
        Principal who = principal.get();
        return who == null ? Principal.anonymous() : who;
    }

    public boolean isAdmin() {
        return currentPrincipal().isAdmin();
    }

    /** Whether the session belongs to the current principal (or they are admin). */
    public boolean isOwner(SessionInfo info) {
        if (info == null) return false;
        Principal who = currentPrincipal();
        if (who.isAdmin()) return true;
        return !who.id().isBlank() && who.id().equals(info.ownerId());
    }

    /**
     * A 403 response when access is denied, {@code null} otherwise. Unknown
     * sessions are allowed through so the handler answers 404/empty.
     */
    public ResponseEntity<Map<String, Object>> requireAccess(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) return null;
        SessionId id;
        try {
            id = SessionId.parse(sessionId);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
        SessionInfo info = sessions.info(id).orElse(null);
        if (info == null || isOwner(info)) return null;
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("_tag", "Forbidden", "message", "not session owner"));
    }
}
