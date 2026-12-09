package de.augmentia.qoc.host.legacy;

import de.augmentia.qoc.host.security.AuthMode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class OidcPrincipalBridgeFilterTest {

    private final de.augmentia.oc.engine.http.security.PrincipalContext principalContext =
            new de.augmentia.oc.engine.http.security.PrincipalContext();

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void mapsTheJwtToTheLegacyPrincipal() throws Exception {
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "none")
                .claim("sub", "alice-sub")
                .claim("preferred_username", "alice")
                .claim("name", "Alice")
                .claim("realm_access", Map.of("roles", List.of("admin", "user")))
                .claim("groups", List.of("team-a"))
                .build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/session");
        MockHttpServletResponse response = new MockHttpServletResponse();

        new OidcPrincipalBridgeFilter(principalContext)
                .doFilter(request, response, (req, res) -> {
                });

        var principal = principalContext.get();
        assertThat(principal.id()).isEqualTo("alice");
        assertThat(principal.name()).isEqualTo("Alice");
        assertThat(principal.roles()).containsExactly("admin", "user");
        assertThat(principal.groups()).containsExactly("team-a");
        assertThat(principal.authMode())
                .isEqualTo(de.augmentia.oc.engine.http.security.AuthMode.OIDC);
    }

    @Test
    void leavesTheContextUntouchedWithoutAJwt() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/session");
        MockHttpServletResponse response = new MockHttpServletResponse();

        new OidcPrincipalBridgeFilter(principalContext)
                .doFilter(request, response, (req, res) -> {
                });

        assertThat(principalContext.get().id()).isEqualTo("anonymous");
    }

    @Test
    void oidcModePassesWithAnAuthenticatedPrincipal() throws Exception {
        principalContext.set(de.augmentia.oc.engine.http.security.Principal.opencode());
        java.util.concurrent.atomic.AtomicBoolean chain = new java.util.concurrent.atomic.AtomicBoolean();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/health");
        MockHttpServletResponse response = new MockHttpServletResponse();

        new LegacySecurityFilter(principalContext, new de.augmentia.qoc.host.security.SecuritySettings("oidc", "", ""),
                "", "", "")
                .doFilter(request, response, (req, res) -> chain.set(true));

        assertThat(chain).isTrue();
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void oidcModeRejectsAnonymous() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/health");
        MockHttpServletResponse response = new MockHttpServletResponse();

        new LegacySecurityFilter(principalContext, new de.augmentia.qoc.host.security.SecuritySettings("oidc", "", ""),
                "", "", "")
                .doFilter(request, response, (req, res) -> {
                });

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getHeader("WWW-Authenticate")).isEqualTo("Bearer");
    }
}
