package de.augmentia.qoc.host.http;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WorkflowRedirectControllerTest {

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new WorkflowRedirectController()).build();

    @Test
    void redirectsTheRoot() throws Exception {
        mvc.perform(get("/workflow"))
                .andExpect(status().isTemporaryRedirect())
                .andExpect(header().string("Location", "/"));
    }

    @Test
    void redirectsNestedPaths() throws Exception {
        mvc.perform(get("/workflow/customer.onboarding"))
                .andExpect(status().isTemporaryRedirect())
                .andExpect(header().string("Location", "/customer.onboarding"));
    }
}
