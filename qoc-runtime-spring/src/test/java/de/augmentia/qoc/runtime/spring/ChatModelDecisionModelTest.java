package de.augmentia.qoc.runtime.spring;

import de.augmentia.oc.engine.core.model.DecisionRequest;
import de.augmentia.oc.engine.core.model.DecisionResult;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ChatModelDecisionModelTest {

    @Test
    void sendsAStructuredPromptAndReturnsTheAnswer() {
        CapturingChatModel model = new CapturingChatModel(" approve ");
        DecisionResult result = new ChatModelDecisionModel(model).decide(new DecisionRequest(
                "hitl", "continue?", List.of("deploy?"), "context text", Map.of("scope", "prod")));

        assertThat(model.lastPrompt.getInstructions().getFirst().getText())
                .contains("Task: hitl")
                .contains("Question: continue?")
                .contains("Question: deploy?")
                .contains("context text")
                .contains("scope: prod");
        assertThat(result.answer()).isEqualTo("approve");
        assertThat(result.answers()).containsExactly("approve");
        assertThat(result.taskType()).isEqualTo("hitl");
        assertThat(result.latencyMillis()).isGreaterThanOrEqualTo(0);
    }

    @Test
    void emptyModelAnswerYieldsNoAnswers() {
        DecisionResult result = new ChatModelDecisionModel(new CapturingChatModel("  "))
                .decide(new DecisionRequest("routing", "", List.of(), "", Map.of()));

        assertThat(result.answer()).isEmpty();
        assertThat(result.answers()).isEmpty();
    }

    private static final class CapturingChatModel implements ChatModel {
        private final String answer;
        private Prompt lastPrompt;

        private CapturingChatModel(String answer) {
            this.answer = answer;
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            this.lastPrompt = prompt;
            return new ChatResponse(List.of(new Generation(new AssistantMessage(answer))));
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            return Flux.just(call(prompt));
        }

        @Override
        public ChatOptions getOptions() {
            return ChatOptions.builder().build();
        }
    }
}
