package de.augmentia.oc.engine.adapter.langchain4j.guardrails;

import de.augmentia.oc.engine.core.contract.hook.HookContexts;
import de.augmentia.oc.engine.core.contract.hook.HookResult;
import de.augmentia.oc.engine.core.contract.provider.GenerationOptions;
import de.augmentia.oc.engine.core.contract.provider.ModelContent;
import de.augmentia.oc.engine.core.contract.provider.ModelEvent;
import de.augmentia.oc.engine.core.contract.provider.ModelMessage;
import de.augmentia.oc.engine.core.contract.provider.ModelRequest;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.model.FinishReason;
import de.augmentia.oc.engine.core.model.ModelId;
import de.augmentia.oc.engine.core.model.ModelRef;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.ProviderId;
import de.augmentia.oc.engine.core.model.TokenCount;

import dev.langchain4j.guardrail.InputGuardrail;
import dev.langchain4j.guardrail.InputGuardrailRequest;
import dev.langchain4j.guardrail.InputGuardrailResult;
import dev.langchain4j.guardrail.OutputGuardrail;
import dev.langchain4j.guardrail.OutputGuardrailRequest;
import dev.langchain4j.guardrail.OutputGuardrailResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

class LangChain4jModelGuardrailsTest {

    private static ModelRequest request(String userText) {
        return new ModelRequest(ModelRef.of(ProviderId.create(), ModelId.create()),
                List.of("system"),
                List.of(new ModelMessage.User(List.of(new ModelContent.Text(userText)))),
                List.of(), Option.none(), GenerationOptions.defaults(), java.util.Map.of(),
                java.util.Map.of(), Option.none());
    }

    private static InputGuardrail input(Function<InputGuardrailRequest, InputGuardrailResult> body) {
        return new InputGuardrail() {
            @Override
            public InputGuardrailResult validate(InputGuardrailRequest request) {
                return body.apply(request);
            }
        };
    }

    private static OutputGuardrail output(Function<OutputGuardrailRequest, OutputGuardrailResult> body) {
        return new OutputGuardrail() {
            @Override
            public OutputGuardrailResult validate(OutputGuardrailRequest request) {
                return body.apply(request);
            }
        };
    }

    private static HookContexts.BeforeModelCall before(ModelRequest request) {
        return new HookContexts.BeforeModelCall(null, null, request);
    }

    private static List<ModelEvent> finishedEvents() {
        return List.of(
                new ModelEvent.TextStarted("block-1"),
                new ModelEvent.TextDelta("block-1", "old"),
                new ModelEvent.TextEnded("block-1", "old"),
                new ModelEvent.Finished(FinishReason.NORMAL, TokenCount.of(1, 2), JsonValue.ofNull()));
    }

    private static HookContexts.AfterModelCall after(List<ModelEvent> events) {
        return new HookContexts.AfterModelCall(null, null, request("question"), events);
    }

    @Test
    void withoutGuardrailsEveryHookContinues() {
        LangChain4jModelGuardrails bridge = LangChain4jModelGuardrails.empty();

        assertThat(bridge.isEmpty()).isTrue();
        assertThat(bridge.beforeModelCall(before(request("hello")))).isInstanceOf(HookResult.Continue.class);
        assertThat(bridge.afterModelCall(after(finishedEvents()))).isInstanceOf(HookResult.Continue.class);
    }

    @Test
    void inputGuardrailFailureRejectsTheModelCall() {
        InputGuardrail failing = new InputGuardrail() {
            @Override
            public InputGuardrailResult validate(InputGuardrailRequest request) {
                return failure("blocked input");
            }
        };
        LangChain4jModelGuardrails bridge = new LangChain4jModelGuardrails(List.of(failing), List.of());

        HookResult result = bridge.beforeModelCall(before(request("hello")));

        assertThat(result).isInstanceOf(HookResult.Reject.class);
        assertThat(((HookResult.Reject) result).reason()).contains("input").contains("blocked input");
    }

    @Test
    void inputGuardrailRewriteReplacesTheUserText() {
        LangChain4jModelGuardrails bridge = new LangChain4jModelGuardrails(
                List.of(input(request -> InputGuardrailResult.successWith("redacted"))), List.of());

        HookResult result = bridge.beforeModelCall(before(request("secret")));

        assertThat(result).isInstanceOf(HookResult.Replace.class);
        ModelRequest rewritten = (ModelRequest) ((HookResult.Replace<?>) result).value();
        ModelMessage.User user = (ModelMessage.User) rewritten.messages().getFirst();
        assertThat(((ModelContent.Text) user.content().getFirst()).text()).isEqualTo("redacted");
    }

    @Test
    void outputGuardrailRewriteReplacesTextEventsAndKeepsFinish() {
        LangChain4jModelGuardrails bridge = new LangChain4jModelGuardrails(List.of(),
                List.of(output(request -> OutputGuardrailResult.successWith("clean"))));

        HookResult result = bridge.afterModelCall(after(finishedEvents()));

        assertThat(result).isInstanceOf(HookResult.Replace.class);
        @SuppressWarnings("unchecked")
        List<ModelEvent> events = (List<ModelEvent>) ((HookResult.Replace<?>) result).value();
        assertThat(events).extracting(e -> e.getClass().getSimpleName())
                .containsExactly("TextStarted", "TextDelta", "TextEnded", "Finished");
        assertThat(events).filteredOn(ModelEvent.TextDelta.class::isInstance)
                .containsExactly(new ModelEvent.TextDelta("block-1", "clean"));
        assertThat(events.getLast()).isInstanceOf(ModelEvent.Finished.class);
    }

    @Test
    void outputGuardrailFatalRejectsTheTurn() {
        OutputGuardrail fatal = new OutputGuardrail() {
            @Override
            public OutputGuardrailResult validate(OutputGuardrailRequest request) {
                return fatal("blocked output");
            }
        };
        LangChain4jModelGuardrails bridge = new LangChain4jModelGuardrails(List.of(), List.of(fatal));

        HookResult result = bridge.afterModelCall(after(finishedEvents()));

        assertThat(result).isInstanceOf(HookResult.Reject.class);
        assertThat(((HookResult.Reject) result).reason()).contains("fatal").contains("blocked output");
    }

    @Test
    void rewriteTextEventsInsertsTextWhenThereWasNone() {
        List<ModelEvent> events = List.of(
                new ModelEvent.Finished(FinishReason.NORMAL, TokenCount.zero(), JsonValue.ofNull()));

        List<ModelEvent> rewritten = LangChain4jModelGuardrails.rewriteTextEvents(events, "added");

        assertThat(rewritten).extracting(e -> e.getClass().getSimpleName())
                .containsExactly("TextStarted", "TextDelta", "TextEnded", "Finished");
    }
}
