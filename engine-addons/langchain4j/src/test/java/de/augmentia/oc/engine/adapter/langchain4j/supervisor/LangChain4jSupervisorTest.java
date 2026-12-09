package de.augmentia.oc.engine.adapter.langchain4j.supervisor;

import de.augmentia.oc.engine.core.port.runtime.Supervisor;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class LangChain4jSupervisorTest {

    private static final Supervisor.Plan PLAN =
            new Supervisor.Plan("ship the feature", List.of("implementer", "reviewer"));

    private static ChatModel replying(String text, AtomicReference<ChatRequest> captured) {
        return new ChatModel() {
            @Override
            public ChatResponse chat(ChatRequest request) {
                if (captured != null) captured.set(request);
                return ChatResponse.builder().aiMessage(AiMessage.from(text)).build();
            }
        };
    }

    @Test
    void delegatesToAKnownAgent() {
        Supervisor.Decision decision = new LangChain4jSupervisor(replying("reviewer", null))
                .next(PLAN, Supervisor.State.initial());

        assertThat(decision.finished()).isFalse();
        assertThat(decision.agent()).isEqualTo("reviewer");
        assertThat(decision.instruction()).contains("ship the feature");
    }

    @Test
    void doneFinishesThePlan() {
        Supervisor.Decision decision = new LangChain4jSupervisor(replying("DONE", null))
                .next(PLAN, Supervisor.State.initial());

        assertThat(decision.finished()).isTrue();
    }

    @Test
    void unknownAgentTerminatesInsteadOfLooping() {
        Supervisor.Decision decision = new LangChain4jSupervisor(replying("tester", null))
                .next(PLAN, Supervisor.State.initial());

        assertThat(decision.finished()).isTrue();
        assertThat(decision.instruction()).contains("unknown agent");
    }

    @Test
    void modelFailureTerminates() {
        ChatModel broken = new ChatModel() {
            @Override
            public ChatResponse chat(ChatRequest request) {
                throw new IllegalStateException("model offline");
            }
        };

        Supervisor.Decision decision = new LangChain4jSupervisor(broken)
                .next(PLAN, Supervisor.State.initial());

        assertThat(decision.finished()).isTrue();
        assertThat(decision.instruction()).contains("model offline");
    }

    @Test
    void promptCarriesGoalAgentsAndState() {
        AtomicReference<ChatRequest> captured = new AtomicReference<>();
        new LangChain4jSupervisor(replying("implementer", captured))
                .next(PLAN, new Supervisor.State(List.of("implementer"), "first draft"));

        String prompt = captured.get().messages().stream()
                .map(Object::toString).reduce("", (a, b) -> a + "\n" + b);
        assertThat(prompt).contains("ship the feature").contains("implementer, reviewer")
                .contains("first draft");
    }

    @Test
    void emptyPlanFinishesWithoutCallingTheModel() {
        Supervisor.Decision decision = new LangChain4jSupervisor(replying("never", null))
                .next(new Supervisor.Plan("goal", List.of()), Supervisor.State.initial());

        assertThat(decision.finished()).isTrue();
    }
}
