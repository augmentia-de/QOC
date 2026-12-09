package de.augmentia.qoc.host.http;

import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.qoc.host.security.PrincipalContext;
import de.augmentia.qoc.host.security.SecuritySettings;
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

    private MockMvc mvc(SecuritySettings security) {
        return MockMvcBuilders.standaloneSetup(new TestServiceController(security, principal)).build();
    }

    private MockMvc local() {
        return mvc(new SecuritySettings("", "", ""));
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
        MockMvc secured = mvc(new SecuritySettings("basic", "", "secret"));
        principal.set(Principal.anonymous());
        secured.perform(get("/api/test/decrement"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"));

        principal.set(Principal.localAdmin());
        secured.perform(get("/api/test/decrement"))
                .andExpect(status().isOk());
    }
}
