package de.augmentia.qoc.host.legacy;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Strangler Fig S3: maps the Spring Security JWT authentication to the legacy
 * {@code PrincipalContext}, so the Quarkus-era resources see an OIDC principal
 * without knowing Spring Security.
 *
 * <p>Roles come from {@code realm_access.roles} (Keycloak), {@code roles}, or
 * {@code groups}. Runs before {@link LegacySecurityFilter}.</p>
 */
@Order(org.springframework.core.Ordered.HIGHEST_PRECEDENCE + 10)
public final class OidcPrincipalBridgeFilter extends OncePerRequestFilter {

    private final de.augmentia.oc.engine.http.security.PrincipalContext principalContext;

    public OidcPrincipalBridgeFilter(de.augmentia.oc.engine.http.security.PrincipalContext principalContext) {
        this.principalContext = principalContext;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwt) {
            Map<String, Object> claims = jwt.getToken().getClaims();
            String id = first(claims, "preferred_username", "sub");
            String name = first(claims, "name", "preferred_username", "sub");
            List<String> roles = roles(claims);
            List<String> groups = strings(claims.get("groups"));
            this.principalContext.set(new de.augmentia.oc.engine.http.security.Principal(
                    id, name, roles, groups,
                    de.augmentia.oc.engine.http.security.AuthMode.OIDC, "oidc",
                    new LinkedHashMap<>(claims), jwt.getToken().getTokenValue()));
        }
        chain.doFilter(request, response);
    }

    private static String first(Map<String, Object> claims, String... keys) {
        for (String key : keys) {
            Object value = claims.get(key);
            if (value != null && !String.valueOf(value).isBlank()) return String.valueOf(value);
        }
        return "anonymous";
    }

    @SuppressWarnings("unchecked")
    private static List<String> roles(Map<String, Object> claims) {
        List<String> roles = new ArrayList<>();
        if (claims.get("realm_access") instanceof Map<?, ?> realm
                && realm.get("roles") instanceof List<?> realmRoles) {
            realmRoles.forEach(role -> roles.add(String.valueOf(role)));
        }
        roles.addAll(strings(claims.get("roles")));
        return List.copyOf(roles);
    }

    private static List<String> strings(Object value) {
        if (value instanceof List<?> list) {
            return list.stream().filter(java.util.Objects::nonNull).map(String::valueOf).toList();
        }
        return List.of();
    }
}
