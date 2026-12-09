package de.augmentia.oc.engine.adapter.langchain4j.decision;

import de.augmentia.oc.engine.core.model.DecisionRequest;
import de.augmentia.oc.engine.core.model.DecisionResult;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

class LangChain4jDecisionModelTest {

    private static ChatModel model(Function<ChatRequest, ChatResponse> reply) {
        return new ChatModel() {
            @Override
            public ChatResponse chat(ChatRequest request) {
                return reply.apply(request);
            }
        };
    }

    private static ChatModel replying(String text) {
        return model(request -> ChatResponse.builder().aiMessage(AiMessage.from(text)).build());
    }

    private static DecisionRequest request(String taskType, Map<String, Object> options) {
        return new DecisionRequest(taskType, "Is this safe?", List.of(), "some context", options);
    }

    @Test
    void parsesYesNo() {
        DecisionResult yes = new LangChain4jDecisionModel(replying("YES"))
                .decide(request("permission_risk", Map.of()));
        DecisionResult no = new LangChain4jDecisionModel(replying("no"))
                .decide(request("permission_risk", Map.of()));

        assertThat(yes.answer()).isEqualTo("yes");
        assertThat(yes.noul()).isFalse();
        assertThat(no.answer()).isEqualTo("no");
    }

    @Test
    void parsesChoiceAgainstConfiguredOptions() {
        DecisionResult result = new LangChain4jDecisionModel(replying("Reject"))
                .decide(request("route_choice", Map.of("options", Map.of("approve", "Approve", "reject", "Reject"))));

        assertThat(result.answer()).isEqualTo("reject");
        assertThat(result.noul()).isFalse();
    }

    @Test
    void parsesScaleNumberToLevel() {
        DecisionResult result = new LangChain4jDecisionModel(replying("3"))
                .decide(request("quality_score", Map.of("levels", List.of("low", "medium", "high"))));

        assertThat(result.answer()).isEqualTo("high");
    }

    @Test
    void unparsableReplyFailsOpen() {
        DecisionResult result = new LangChain4jDecisionModel(replying("maybe later"))
                .decide(request("permission_risk", Map.of()));

        assertThat(result.answer()).isEmpty();
        assertThat(result.noul()).isTrue();
        assertThat(result.probabilities()).allMatch(p -> p == 0.0);
    }

    @Test
    void providerErrorFailsOpen() {
        ChatModel broken = model(request -> {
            throw new IllegalStateException("model offline");
        });

        DecisionResult result = new LangChain4jDecisionModel(broken)
                .decide(request("permission_risk", Map.of()));

        assertThat(result.answer()).isEmpty();
        assertThat(result.noul()).isTrue();
    }

    @Test
    void promptCarriesTypeQuestionContextAndOptions() {
        DecisionRequest request = new DecisionRequest("route", "Which team?", List.of(),
                "x".repeat(5000), Map.of("type", "choice", "options", Map.of("a", "Team A", "b", "Team B")));

        String prompt = LangChain4jDecisionModel.prompt(request, "Which team?", "choice");

        assertThat(prompt).contains("Decision type: choice")
                .contains("Question: Which team?")
                .contains("Context: ")
                .contains("Answer with exactly one of these keys:")
                .contains("a")
                .contains("b");
        assertThat(prompt.length()).isLessThan(5000);
    }

    @Test
    void resolvesTypeFromTaskTypeAndOptions() {
        assertThat(LangChain4jDecisionModel.resolveType("classify_intent", Map.of())).isEqualTo("choice");
        assertThat(LangChain4jDecisionModel.resolveType("quality_score", Map.of())).isEqualTo("scale");
        assertThat(LangChain4jDecisionModel.resolveType("permission_risk", Map.of())).isEqualTo("yesno");
        assertThat(LangChain4jDecisionModel.resolveType("anything", Map.of("type", "scale"))).isEqualTo("scale");
    }

    @Test
    void unavailableWithoutModel() {
        DecisionResult result = new LangChain4jDecisionModel(null)
                .decide(request("permission_risk", Map.of()));

        assertThat(new LangChain4jDecisionModel(null).isAvailable()).isFalse();
        assertThat(result.noul()).isTrue();
    }
}
