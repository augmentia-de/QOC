package de.augmentia.qoc.host.http;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SchemaControllerTest {

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new SchemaController()).build();

    @Test
    void convertsARecordClassToJsonSchema() throws Exception {
        mvc.perform(post("/api/schema/from-class")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"className\":\"de.augmentia.qoc.host.config.QocProperties$Models\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.schema").exists());
    }

    @Test
    void unknownClassIsNotFound() throws Exception {
        mvc.perform(post("/api/schema/from-class")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"className\":\"no.such.Class\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("class not found: no.such.Class"));
    }

    @Test
    void validatesTheEngineSchemaSubset() throws Exception {
        mvc.perform(post("/api/schema/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"schema\":{\"type\":\"object\",\"properties\":{\"a\":{\"type\":\"string\"}}}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true));
    }

    @Test
    void missingClassNameKeepsTheLegacyNotFoundBehaviour() throws Exception {
        // String.valueOf(null) is "null", so the legacy resource reports the
        // class as not found instead of a bad request.
        mvc.perform(post("/api/schema/from-class")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isNotFound());
    }
}
