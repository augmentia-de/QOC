package de.augmentia.qoc.host.legacy;

import de.augmentia.qoc.host.security.AuthMode;
import de.augmentia.qoc.host.security.SecuritySettings;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * Strangler Fig S3: port of the Quarkus {@code BasicAuthFilter} as a servlet
 * filter. Sets the legacy {@code PrincipalContext} for the request.
 *
 * <p>Supported: local mode (no password → local admin), HTTP Basic (user
 * {@code opencode}), system token. OIDC/PROXY/MCP-OAuth are not bridged yet and
 * answer 401 with a Bearer challenge.</p>
 */
@org.springframework.core.annotation.Order(org.springframework.core.Ordered.HIGHEST_PRECEDENCE + 20)
public final class LegacySecurityFilter extends OncePerRequestFilter {

    private final de.augmentia.oc.engine.http.security.PrincipalContext principalContext;
    private final SecuritySettings settings;
    private final String password;
    private final String systemToken;
    private final String systemRoles;

    public LegacySecurityFilter(de.augmentia.oc.engine.http.security.PrincipalContext principalContext,
            SecuritySettings settings, String password, String systemToken, String systemRoles) {
        this.principalContext = principalContext;
        this.settings = settings;
        this.password = password;
        this.systemToken = systemToken;
        this.systemRoles = systemRoles;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        String path = request.getRequestURI();
        try {
            if (skipped(path)) {
                chain.doFilter(request, response);
                return;
            }
            if (systemToken(request)) {
                chain.doFilter(request, response);
                return;
            }
            AuthMode mode = this.settings.mode();
            if (mode == AuthMode.NONE) {
                if (isBlank(this.password)) {
                    this.principalContext.set(
                            de.augmentia.oc.engine.http.security.Principal.localAdmin());
                    chain.doFilter(request, response);
                    return;
                }
                mode = AuthMode.BASIC;
            }
            if (mode != AuthMode.BASIC) {
                var current = this.principalContext.get();
                if (current == null || "anonymous".equals(current.id()) || "unknown".equals(current.id())) {
                    this.principalContext.set(
                            de.augmentia.oc.engine.http.security.Principal.anonymous());
                    unauthorized(response, mode);
                    return;
                }
                chain.doFilter(request, response);
                return;
            }
            if (isBlank(this.password)) {
                this.principalContext.set(
                        de.augmentia.oc.engine.http.security.Principal.anonymous());
                chain.doFilter(request, response);
                return;
            }
            if (!basic(request)) {
                this.principalContext.set(
                        de.augmentia.oc.engine.http.security.Principal.anonymous());
                unauthorized(response, AuthMode.BASIC);
                return;
            }
            chain.doFilter(request, response);
        } finally {
            this.principalContext.set(de.augmentia.oc.engine.http.security.Principal.anonymous());
        }
    }

    private boolean systemToken(HttpServletRequest request) {
        String header = request.getHeader("X-System-Token");
        if (isBlank(header) || isBlank(this.systemToken) || "disabled".equalsIgnoreCase(this.systemToken.trim())
                || !constantTimeEquals(header.trim(), this.systemToken.trim())) {
            return false;
        }
        List<String> roles = new ArrayList<>();
        for (String role : this.systemRoles.split(",")) {
            if (!role.isBlank()) roles.add(role.trim());
        }
        if (roles.isEmpty()) roles = List.of("system");
        this.principalContext.set(new de.augmentia.oc.engine.http.security.Principal(
                "system", "system", roles, List.of(), de.augmentia.oc.engine.http.security.AuthMode.NONE,
                "system", Map.of()));
        return true;
    }

    private boolean basic(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header == null || !header.regionMatches(true, 0, "Basic ", 0, 6)) {
            return false;
        }
        try {
            String decoded = new String(Base64.getDecoder().decode(header.substring(6).trim()),
                    StandardCharsets.UTF_8);
            int colon = decoded.indexOf(':');
            if (colon < 0 || !"opencode".equals(decoded.substring(0, colon))
                    || !constantTimeEquals(this.password, decoded.substring(colon + 1))) {
                return false;
            }
            this.principalContext.set(de.augmentia.oc.engine.http.security.Principal.opencode());
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static boolean skipped(String path) {
        if (path == null) return false;
        return path.equals("/metrics") || path.equals("/audit")
                || path.endsWith("/config.js")
                || path.endsWith("/.well-known/agent-card.json")
                || path.contains("/health/live") || path.contains("/health/ready")
                || path.startsWith("/q/health/");
    }

    private static void unauthorized(HttpServletResponse response, AuthMode mode) throws IOException {
        String challenge = (mode == AuthMode.OIDC || mode == AuthMode.MCP_OAUTH)
                ? "Bearer" : "Basic realm=\"Secure Area\"";
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setHeader("WWW-Authenticate", challenge);
        response.setContentType("application/json");
        response.getWriter().write("{\"_tag\":\"UnauthorizedError\",\"message\":\"authentication required\"}");
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static boolean constantTimeEquals(String left, String right) {
        if (left == null || right == null) return false;
        return MessageDigest.isEqual(left.getBytes(StandardCharsets.UTF_8),
                right.getBytes(StandardCharsets.UTF_8));
    }
}
