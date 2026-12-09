package de.augmentia.qoc.host.legacy;

import de.augmentia.qoc.host.http.HealthController;
import de.augmentia.qoc.host.security.SecuritySettings;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Base64;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class LegacySecurityFilterTest {

    private final de.augmentia.oc.engine.http.security.PrincipalContext principal =
            new de.augmentia.oc.engine.http.security.PrincipalContext();

    private MockMvc mvc(SecuritySettings settings, String password) {
        return MockMvcBuilders.standaloneSetup(new HealthController())
                .addFilters(new LegacySecurityFilter(principal, settings, password, "disabled", "system"))
                .build();
    }

    @Test
    void localModeRunsAsAdmin() throws Exception {
        mvc(new SecuritySettings("", "", ""), "").perform(get("/health"))
                .andExpect(status().isOk());
    }

    @Test
    void basicModeRejectsMissingCredentials() throws Exception {
        mvc(new SecuritySettings("basic", "", "secret"), "secret").perform(get("/health"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Basic realm=\"Secure Area\""))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("UnauthorizedError")));
    }

    @Test
    void basicModeAcceptsTheOpencodeUser() throws Exception {
        String token = Base64.getEncoder().encodeToString("opencode:secret".getBytes());
        mvc(new SecuritySettings("basic", "", "secret"), "secret")
                .perform(get("/health").header("Authorization", "Basic " + token))
                .andExpect(status().isOk());
    }

    @Test
    void basicModeRejectsAWrongPassword() throws Exception {
        String token = Base64.getEncoder().encodeToString("opencode:wrong".getBytes());
        mvc(new SecuritySettings("basic", "", "secret"), "secret")
                .perform(get("/health").header("Authorization", "Basic " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void oidcModeAnswersWithABearerChallenge() throws Exception {
        mvc(new SecuritySettings("oidc", "", ""), "").perform(get("/health"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"));
    }

    @Test
    void configJsIsAlwaysPublic() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/config.js");
        MockHttpServletResponse response = new MockHttpServletResponse();
        new LegacySecurityFilter(principal, new SecuritySettings("basic", "", "secret"), "secret", "", "")
                .doFilter(request, response, (req, res) -> ((MockHttpServletResponse) res).setStatus(200));
        org.assertj.core.api.Assertions.assertThat(response.getStatus()).isEqualTo(200);
    }
}
