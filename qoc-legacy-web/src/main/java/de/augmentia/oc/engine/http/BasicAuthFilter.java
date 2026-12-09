package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.http.security.AuthMode;
import de.augmentia.oc.engine.http.security.Principal;
import de.augmentia.oc.engine.http.security.PrincipalContext;
import de.augmentia.oc.engine.http.security.SecurityConfig;
import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.Provider;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/** HTTP Basic auth (HS: username {@code opencode}); disabled when no password/mode requires it. */
@Provider
@Priority(Priorities.AUTHENTICATION)
public class BasicAuthFilter implements ContainerRequestFilter {
    private static final Logger LOG = Logger.getLogger(BasicAuthFilter.class.getName());

    @Inject
    EngineConfig config;

    @Inject
    SecurityConfig securityConfig;

    @Inject
    PrincipalContext principalContext;

    @jakarta.inject.Inject
    @org.eclipse.microprofile.config.inject.ConfigProperty(name = "engine.system.token", defaultValue = "disabled")
    String systemToken;

    @jakarta.inject.Inject
    @org.eclipse.microprofile.config.inject.ConfigProperty(name = "engine.system.roles", defaultValue = "system")
    String systemRoles;

    @Override
    public void filter(ContainerRequestContext request) {
        String path = request.getUriInfo().getPath();
        if (path != null && (path.equals("health/live") || path.equals("health/ready")
                || path.endsWith("/health/live") || path.endsWith("/health/ready")
                || path.startsWith("q/health/") || path.startsWith("/q/health/"))) {
            return;
        }
        if ("metrics".equals(path) || "audit".equals(path)) return;
        // The UI needs /config.js before login to discover the OIDC issuer.
        // getPath() may include a leading slash or the /api prefix, so match
        // the suffix to be safe.
        if (path != null && path.endsWith("config.js")) return;

        // System-token auth: service accounts (background jobs, automation).
        String systemTokenHeader = request.getHeaderString("X-System-Token");
        if (systemTokenHeader != null && !systemTokenHeader.isBlank()
                && systemToken != null && !systemToken.isBlank()
                && !"disabled".equalsIgnoreCase(systemToken.trim())
                && constantTimeEquals(systemTokenHeader.trim(), systemToken.trim())) {
            List<String> roles = List.of(systemRoles.split(","));
            List<String> cleaned = new java.util.ArrayList<>();
            for (String r : roles) {
                String t = r.trim();
                if (!t.isBlank()) cleaned.add(t);
            }
            if (cleaned.isEmpty()) cleaned = List.of("system");
            principalContext.set(new Principal("system", "system", cleaned, List.of(),
                    AuthMode.NONE, "system", Map.of()));
            LOG.log(Level.FINE, "security.system_token_success");
            return;
        }

        AuthMode mode = securityConfig == null ? AuthMode.NONE : securityConfig.mode();
        if (mode == AuthMode.NONE) {
            String password = config.password();
            if (password == null || password.isBlank()) {
                // Local, login-free mode: treat the caller as a local admin.
                principalContext.set(Principal.localAdmin());
                return;
            }
            mode = AuthMode.BASIC;
        }
        if (mode != AuthMode.BASIC) {
            if (!securityConfig.authenticationRequired() && (config.password() == null || config.password().isBlank())) {
                principalContext.set(Principal.anonymous());
                return;
            }
            if (mode == AuthMode.OIDC || mode == AuthMode.PROXY || mode == AuthMode.MCP_OAUTH) {
                Principal current = principalContext.get();
                if (current == null || "anonymous".equals(current.id()) || "unknown".equals(current.id())) {
                    principalContext.set(Principal.anonymous());
                    abort(request, mode);
                    return;
                }
                return;
            }
            // other modes: keep existing behavior
            if (principalContext.get() == null || "anonymous".equals(principalContext.get().id())) {
                principalContext.set(new Principal("unknown", "unknown", List.of(), List.of(), mode, mode.name().toLowerCase(), Map.of()));
            }
            return;
        }

        String password = config.password();
        if (password == null || password.isBlank()) {
            principalContext.set(Principal.anonymous());
            return;
        }

        String header = request.getHeaderString(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.regionMatches(true, 0, "Basic ", 0, 6)) {
            principalContext.set(Principal.anonymous());
            LOG.log(Level.WARNING, "security.basic_auth_failed path={0}", request.getUriInfo().getPath());
            abort(request);
            return;
        }
        try {
            String decoded = new String(Base64.getDecoder().decode(header.substring(6).trim()),
                    StandardCharsets.UTF_8);
            int colon = decoded.indexOf(':');
            if (colon < 0
                    || !"opencode".equals(decoded.substring(0, colon))
                    || !constantTimeEquals(password, decoded.substring(colon + 1))) {
                principalContext.set(Principal.anonymous());
                abort(request);
                return;
            }
            principalContext.set(Principal.opencode());
            LOG.log(Level.FINE, "security.basic_auth_success");
        } catch (IllegalArgumentException e) {
            principalContext.set(Principal.anonymous());
            abort(request);
        }
    }

    private static void abort(ContainerRequestContext request) {
        abort(request, AuthMode.BASIC);
    }

    private static void abort(ContainerRequestContext request, AuthMode mode) {
        String challenge = (mode == AuthMode.OIDC || mode == AuthMode.MCP_OAUTH)
                ? "Bearer" : "Basic realm=\"Secure Area\"";
        request.abortWith(Response.status(Response.Status.UNAUTHORIZED)
                .header(HttpHeaders.WWW_AUTHENTICATE, challenge)
                .entity(Map.of("_tag", "UnauthorizedError", "message", "authentication required"))
                .build());
    }

    private static boolean constantTimeEquals(String left, String right) {
        if (left == null || right == null) return false;
        return MessageDigest.isEqual(left.getBytes(StandardCharsets.UTF_8),
                right.getBytes(StandardCharsets.UTF_8));
    }
}
