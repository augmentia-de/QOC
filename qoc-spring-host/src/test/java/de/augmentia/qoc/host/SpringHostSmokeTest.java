package de.augmentia.qoc.host;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
@AutoConfigureMockMvc
@Testcontainers
class SpringHostSmokeTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    TestRestTemplate rest;

    @Autowired
    MockMvc mvc;

    @Autowired
    de.augmentia.oc.engine.core.wiring.Stores stores;

    @Autowired
    de.augmentia.qoc.runtime.spring.agent.QocEngineAgent qocEngineAgent;

    @Test
    void healthEndpointAnswers() {
        ResponseEntity<Map> response = rest.getForEntity("/health", Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("status", "UP");
    }

    @Test
    void actuatorHealthIsAvailable() {
        assertThat(rest.getForEntity("/actuator/health", String.class).getStatusCode())
                .isEqualTo(HttpStatus.OK);
    }

    @Test
    void legacyJaxRsResourcesAreServedThroughTheBridge() throws Exception {
        mvc.perform(get("/api/hitl/summary"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.permissions").exists());

        mvc.perform(get("/api/test/decrement").param("value", "10"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.result").value(9));

        mvc.perform(get("/api/session"))
                .andExpect(status().isOk());
    }

    @Test
    void theQocEngineAgentRunsATurnOnTheEngine() {
        org.springframework.ai.agent.RunIdentification runId =
                org.springframework.ai.agent.RunIdentification.random();
        newSessionFor(de.augmentia.qoc.runtime.spring.feature.QocRunSessions.of(runId));

        String output = qocEngineAgent.result("hello", runId).output();

        assertThat(output).isNotNull();
    }

    private void newSessionFor(de.augmentia.oc.engine.core.model.SessionId session) {
        java.time.Instant now = java.time.Instant.now();
        de.augmentia.oc.engine.core.model.ProjectId project =
                de.augmentia.oc.engine.core.model.ProjectId.create();
        stores.sessions().put(new de.augmentia.oc.engine.core.model.SessionInfo(session, project,
                new de.augmentia.oc.engine.core.model.Location(java.nio.file.Path.of("workspace"), project,
                        de.augmentia.oc.engine.core.model.Option.none()),
                "agent-session", de.augmentia.oc.engine.core.model.AgentId.create(),
                de.augmentia.oc.engine.core.model.Option.none(), java.util.List.of(),
                de.augmentia.oc.engine.core.model.Money.zero(),
                de.augmentia.oc.engine.core.model.TokenCount.zero(), now, now,
                de.augmentia.oc.engine.core.model.Option.none(),
                de.augmentia.oc.engine.core.model.Option.none(), 0,
                de.augmentia.oc.engine.core.model.Option.none(), "local"));
    }

    @Test
    void workflowPathsRedirectToTheSpa() throws Exception {
        mvc.perform(get("/workflow/customer.onboarding"))
                .andExpect(status().isTemporaryRedirect())
                .andExpect(header().string("Location", "/customer.onboarding"));
    }

    @Test
    void theSpringJournalIsTheStoreBundleJournal() {
        assertThat(stores.journal()).isInstanceOf(de.augmentia.qoc.persistence.spring.QocSessionJournal.class);
    }

    private de.augmentia.oc.engine.core.model.SessionId newSession() {
        de.augmentia.oc.engine.core.model.SessionId session =
                de.augmentia.oc.engine.core.model.SessionId.create();
        java.time.Instant now = java.time.Instant.now();
        de.augmentia.oc.engine.core.model.ProjectId project =
                de.augmentia.oc.engine.core.model.ProjectId.create();
        stores.sessions().put(new de.augmentia.oc.engine.core.model.SessionInfo(session, project,
                new de.augmentia.oc.engine.core.model.Location(java.nio.file.Path.of("workspace"), project,
                        de.augmentia.oc.engine.core.model.Option.none()),
                "title", de.augmentia.oc.engine.core.model.AgentId.create(),
                de.augmentia.oc.engine.core.model.Option.none(), java.util.List.of(),
                de.augmentia.oc.engine.core.model.Money.zero(),
                de.augmentia.oc.engine.core.model.TokenCount.zero(), now, now,
                de.augmentia.oc.engine.core.model.Option.none(),
                de.augmentia.oc.engine.core.model.Option.none(), 0,
                de.augmentia.oc.engine.core.model.Option.none(), "local"));
        return session;
    }

    @Test
    void messageHistoryIsServedFromTheConversationStore() throws Exception {
        de.augmentia.oc.engine.core.model.SessionId session = newSession();
        java.time.Instant now = java.time.Instant.now();
        stores.conversation().insert(session, stores.conversation().nextSeq(session),
                new de.augmentia.oc.engine.core.model.Message.UserMessage(
                        de.augmentia.oc.engine.core.model.MessageId.create(), "hello", java.util.List.of(),
                        java.util.List.of(), java.util.List.of(), java.util.Map.of(), now));

        mvc.perform(get("/api/session/" + session.value() + "/messages"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.data[0].type").value("UserMessage"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.data[0].text").value("hello"));

        mvc.perform(get("/api/session/not-a-session/messages"))
                .andExpect(status().isBadRequest());
    }
}
