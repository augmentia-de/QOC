package de.augmentia.qoc.host.http;

import de.augmentia.oc.engine.http.security.Principal;
import de.augmentia.oc.engine.http.security.PrincipalContext;
import de.augmentia.oc.engine.http.security.SecurityConfig;
import de.augmentia.oc.engine.http.EngineConfig;
import org.springframework.test.util.ReflectionTestUtils;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TestServiceControllerTest {

    private final PrincipalContext principal = new PrincipalContext();

    private static SecurityConfig security(String mode, String password) {
        EngineConfig engineConfig = new EngineConfig();
        ReflectionTestUtils.setField(engineConfig, "password", password);
        SecurityConfig config = new SecurityConfig();
        ReflectionTestUtils.setField(config, "config", engineConfig);
        ReflectionTestUtils.setField(config, "configuredMode", java.util.Optional.ofNullable(mode));
        return config;
    }

    private MockMvc mvc(SecurityConfig security) {
        return MockMvcBuilders.standaloneSetup(new TestServiceController(security, principal)).build();
    }

    private MockMvc local() {
        return mvc(security(null, ""));
    }

    @Test
    void mcpInitializeAndToolsList() throws Exception {
        local().perform(post("/api/test/mcp").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":1,\"method\":\"initialize\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.serverInfo.name").value("qoc-test-service"));
        local().perform(post("/api/test/mcp").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":2,\"method\":\"tools/list\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.tools.length()").value(2));
    }

    @Test
    void mcpToolCalls() throws Exception {
        local().perform(post("/api/test/mcp").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":3,\"method\":\"tools/call\",\"params\":{\"name\":\"add\",\"arguments\":{\"value\":5}}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.value").value(6));
        local().perform(post("/api/test/mcp").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":4,\"method\":\"tools/call\",\"params\":{\"name\":\"check_stock\",\"arguments\":{\"quantity\":5}}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.remaining").value(2))
                .andExpect(jsonPath("$.result.sufficient").value(true));
    }

    @Test
    void decrementEndpoints() throws Exception {
        local().perform(get("/api/test/decrement").param("value", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value(9));
        local().perform(post("/api/test/decrement").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":4}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value(3));
    }

    @Test
    void basicModeRequiresAPrincipal() throws Exception {
        MockMvc secured = mvc(security("basic", "secret"));
        principal.set(Principal.anonymous());
        secured.perform(get("/api/test/decrement"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"));

        principal.set(Principal.localAdmin());
        secured.perform(get("/api/test/decrement"))
                .andExpect(status().isOk());
    }
}
