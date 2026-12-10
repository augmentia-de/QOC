package de.augmentia.qoc.host.legacy;

import de.augmentia.oc.engine.http.security.AuthMode;
import de.augmentia.oc.engine.http.security.Principal;
import de.augmentia.oc.engine.http.security.PrincipalContext;
import de.augmentia.oc.engine.http.security.SecurityConfig;
import de.augmentia.oc.engine.http.security.TrustedProxy;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Strangler Fig S3: port of the Quarkus {@code TrustedProxyFilter} as a
 * servlet filter. In {@code PROXY} auth mode it accepts identity headers only
 * from configured trusted proxy addresses (the TCP peer, never a client
 * supplied {@code X-Forwarded-For}).
 */
@Order(org.springframework.core.Ordered.HIGHEST_PRECEDENCE + 15)
public final class TrustedProxyServletFilter extends OncePerRequestFilter {

    private final SecurityConfig securityConfig;
    private final PrincipalContext principalContext;

    public TrustedProxyServletFilter(SecurityConfig securityConfig, PrincipalContext principalContext) {
        this.securityConfig = securityConfig;
        this.principalContext = principalContext;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        AuthMode mode = securityConfig == null ? AuthMode.NONE : securityConfig.mode();
        if (mode == AuthMode.PROXY
                && TrustedProxy.isTrusted(securityConfig.trustedProxies(), request.getRemoteAddr())) {
            String user = firstNonBlank(request.getHeader("X-Forwarded-User"),
                    request.getHeader("X-Remote-User"), request.getHeader("Remote-User"));
            if (user != null && !user.isBlank()) {
                List<String> groups = parse(request.getHeader("X-Forwarded-Groups"));
                List<String> roles = parse(request.getHeader("X-Forwarded-Roles"));
                String email = request.getHeader("X-Forwarded-Email");
                principalContext.set(new Principal(user, user, roles, groups,
                        AuthMode.PROXY, "proxy", Map.of("email", email == null ? "" : email)));
            }
        }
        chain.doFilter(request, response);
    }

    private static List<String> parse(String header) {
        if (header == null || header.isBlank()) return List.of();
        List<String> result = new ArrayList<>();
        for (String part : header.split("[,;]")) {
            if (!part.isBlank()) result.add(part.trim());
        }
        return List.copyOf(result);
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value;
        }
        return null;
    }
}
