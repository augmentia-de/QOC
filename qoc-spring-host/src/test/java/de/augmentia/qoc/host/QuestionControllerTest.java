package de.augmentia.qoc.host;

import com.fasterxml.jackson.databind.ObjectMapper;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.port.human.QuestionSource;
import de.augmentia.oc.engine.http.WebQuestionSource;
import de.augmentia.qoc.host.http.QuestionController;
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

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Parity test of the native question controller, ported from the Quarkus
 * {@code QuestionResourceTest}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class QuestionControllerTest {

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
    WebQuestionSource webQuestionSource;

    @Autowired
    ObjectMapper json;

    @Test
    void htmlEscapingCoversAttributeBreakingSingleQuotes() {
        String escaped = QuestionController.escapeHtml("x' onmouseover='alert(1)");
        assertThat(escaped).doesNotContain("'");
        assertThat(escaped).contains("&#39;");
    }

    @Test
    void listsAndResolvesPendingQuestion() throws Exception {
        String sessionBody = mvc.perform(post("/api/session").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String id = json.readTree(sessionBody).path("id").asText();

        CompletableFuture<QuestionSource.Answer> future = new CompletableFuture<>();
        String questionId = webQuestionSource.registerExternalFuture(future, SessionId.parse(id),
                List.of(new QuestionSource.Question("Header", "Which option?", List.of(
                        new QuestionSource.Option("A", "first"),
                        new QuestionSource.Option("B", "second")), false)));

        try {
            mvc.perform(get("/api/questions"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data[?(@.id == '" + questionId + "')].sessionId").value(id));

            mvc.perform(get("/api/session/" + id + "/question"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(questionId))
                    .andExpect(jsonPath("$.questions[0].question").value("Which option?"));

            mvc.perform(post("/api/session/" + id + "/question/" + questionId + "/reply")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"selected\":[\"A\"],\"text\":\"because\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.ok").value(true));

            QuestionSource.Answer answer = future.get(10, TimeUnit.SECONDS);
            assertThat(answer.selected()).containsExactly("A");
            assertThat(answer.text()).isEqualTo("because");
        } finally {
            if (!future.isDone()) {
                future.complete(new QuestionSource.Answer(List.of(), ""));
            }
            webQuestionSource.cleanupExternalFuture(questionId);
            mvc.perform(delete("/api/session/" + id)).andExpect(status().isNoContent());
        }
    }
}
