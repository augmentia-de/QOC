package de.augmentia.qoc.host;

import com.fasterxml.jackson.databind.ObjectMapper;
import de.augmentia.oc.engine.adapter.sql.PendingApprovalSql;
import de.augmentia.oc.engine.core.contract.permission.Reply;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.PermissionRequestId;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.http.Engine;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.time.Instant;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Parity test of the native permission controller, ported from the Quarkus
 * {@code PermissionResourceTest}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class PermissionControllerTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    DataSource dataSource;

    @Autowired
    Engine engine;

    @Autowired
    ObjectMapper json;

    @Test
    void listsAndRepliesDurablePendingPermissions() throws Exception {
        String sessionBody = mvc.perform(post("/api/session").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String id = json.readTree(sessionBody).path("id").asText();

        String requestId = PermissionRequestId.create().value();
        PendingApprovalSql.persistPending(dataSource, requestId, id, "bash",
                "rm -rf /tmp/qoc-test", Instant.now(), Instant.now().plusSeconds(300), null, null);

        try {
            mvc.perform(get("/api/session/" + id + "/permission"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data[?(@.id == '" + requestId + "')].action").value("bash"))
                    .andExpect(jsonPath("$.data[?(@.id == '" + requestId + "')].resources[0]")
                            .value("rm -rf /tmp/qoc-test"));

            mvc.perform(get("/api/hitl/permissions"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data[?(@.id == '" + requestId + "')].sessionId").value(id));

            mvc.perform(get("/api/hitl/summary"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.permissions").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));

            mvc.perform(post("/api/session/" + id + "/permission/" + requestId + "/reply")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"reply\":\"once\"}"))
                    .andExpect(status().isNoContent());
        } finally {
            engine.resolvePermission(SessionId.parse(id), PermissionRequestId.parse(requestId),
                    Reply.ONCE, Option.none());
            mvc.perform(delete("/api/session/" + id)).andExpect(status().isNoContent());
        }
    }

    @Test
    void invalidSessionIdIsABadRequest() throws Exception {
        mvc.perform(get("/api/session/not-a-session/permission"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$._tag").value("BadRequest"));
    }
}
