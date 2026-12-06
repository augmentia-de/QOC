package de.augmentia.oc.engine.runtime.provider.client;

import de.augmentia.oc.engine.core.contract.provider.FailureKind;
import de.augmentia.oc.engine.core.contract.provider.ModelEvent;
import de.augmentia.oc.engine.core.model.FinishReason;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OpenAiEventTranslatorTest {

    @Test
    void nullFrameThrows() {
        assertThatThrownBy(() -> new OpenAiEventTranslator().translate(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void emptyDataReturnsEmpty() {
        assertThat(new OpenAiEventTranslator().translate(new SseReader.SseFrame("message", ""))).isEmpty();
        assertThat(new OpenAiEventTranslator().translate(new SseReader.SseFrame("message", "   "))).isEmpty();
    }

    @Test
    void doneFinishesOnce() {
        OpenAiEventTranslator translator = new OpenAiEventTranslator();
        List<ModelEvent> out = translator.translate(new SseReader.SseFrame("message", "[DONE]"));
        assertThat(out).hasSize(1);
        assertThat(out.get(0)).isInstanceOf(ModelEvent.Finished.class);
        assertThat(translator.translate(new SseReader.SseFrame("message", "[DONE]"))).isEmpty();
    }

    @Test
    void malformedJsonReturnsFailure() {
        List<ModelEvent> out = new OpenAiEventTranslator()
                .translate(new SseReader.SseFrame("message", "{bad"));
        assertThat(out).hasSize(1);
        assertThat(out.get(0)).isInstanceOf(ModelEvent.ProviderFailed.class);
    }

    @Test
    void nonObjectReturnsEmpty() {
        assertThat(new OpenAiEventTranslator()
                .translate(new SseReader.SseFrame("message", "\"x\""))).isEmpty();
    }

    @Test
    void errorObjectReturnsFailure() {
        List<ModelEvent> out = new OpenAiEventTranslator().translate(new SseReader.SseFrame("message",
                "{\"error\":{\"code\":\"rate_limit\",\"type\":\"rate_limit\",\"message\":\"too many\"}}"));
        assertThat(out).hasSize(1);
        assertThat(out.get(0)).isInstanceOf(ModelEvent.ProviderFailed.class);
        assertThat(((ModelEvent.ProviderFailed) out.get(0)).kind())
                .isInstanceOf(FailureKind.RateLimited.class);
    }

    @Test
    void emptyChoicesReturnsEmpty() {
        assertThat(new OpenAiEventTranslator()
                .translate(new SseReader.SseFrame("message", "{\"choices\":[]}"))).isEmpty();
    }

    @Test
    void translatesTextAndUsage() {
        OpenAiEventTranslator translator = new OpenAiEventTranslator();
        List<ModelEvent> events = new ArrayList<>();
        events.addAll(translator.translate(frame("{\"choices\":[{\"delta\":{\"content\":\"Hel\"}}]}")));
        events.addAll(translator.translate(frame("{\"choices\":[{\"delta\":{\"content\":\"lo\"}}]}")));
        events.addAll(translator.translate(frame("{\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}")));
        events.addAll(translator.translate(frame("{\"choices\":[],\"usage\":{\"prompt_tokens\":3,\"completion_tokens\":4}}")));
        events.addAll(translator.translate(frame("[DONE]")));

        assertThat(events).extracting(event -> event.getClass().getSimpleName())
                .containsExactly("TextStarted", "TextDelta", "TextDelta", "TextEnded", "Finished");
        ModelEvent.Finished finished = (ModelEvent.Finished) events.getLast();
        assertThat(finished.reason()).isEqualTo(FinishReason.NORMAL);
        assertThat(finished.usage().total()).isEqualTo(7);
    }

    @Test
    void reasoningDelta() {
        OpenAiEventTranslator translator = new OpenAiEventTranslator();
        List<ModelEvent> out = translator.translate(new SseReader.SseFrame("message",
                "{\"choices\":[{\"delta\":{\"reasoning_content\":\"think\"}}]}"));
        assertThat(out).hasSize(2);
        assertThat(out.get(0)).isInstanceOf(ModelEvent.ReasoningStarted.class);
        assertThat(out.get(1)).isInstanceOf(ModelEvent.ReasoningDelta.class);
    }

    @Test
    void finishReasonLength() {
        OpenAiEventTranslator translator = new OpenAiEventTranslator();
        translator.translate(new SseReader.SseFrame("message",
                "{\"choices\":[{\"delta\":{\"content\":\"hi\"},\"finish_reason\":\"length\"}]}"));
        List<ModelEvent> out = translator.translate(new SseReader.SseFrame("message", "[DONE]"));
        assertThat(out).anyMatch(event -> event instanceof ModelEvent.Finished);
        assertThat(((ModelEvent.Finished) out.getLast()).reason()).isEqualTo(FinishReason.LENGTH_LIMIT);
    }

    @Test
    void mapsContentFilterAndUnknownFinish() {
        OpenAiEventTranslator filter = new OpenAiEventTranslator();
        filter.translate(frame("{\"choices\":[{\"delta\":{},\"finish_reason\":\"content_filter\"}]}"));
        List<ModelEvent> filterEvents = filter.translate(frame("[DONE]"));
        assertThat(((ModelEvent.Finished) filterEvents.getLast()).reason())
                .isEqualTo(FinishReason.CONTENT_FILTER);

        OpenAiEventTranslator unknown = new OpenAiEventTranslator();
        unknown.translate(frame("{\"choices\":[{\"delta\":{\"content\":\"x\"}}]}"));
        List<ModelEvent> unknownEvents = unknown.translate(frame("[DONE]"));
        assertThat(((ModelEvent.Finished) unknownEvents.getLast()).reason())
                .isEqualTo(FinishReason.UNKNOWN);
    }

    @Test
    void translatesToolCallsSplitAcrossChunks() {
        OpenAiEventTranslator translator = new OpenAiEventTranslator();
        List<ModelEvent> events = new ArrayList<>();
        events.addAll(translator.translate(frame(
                "{\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"call_1\","
                        + "\"function\":{\"name\":\"read\",\"arguments\":\"{\\\"path\\\":\"}}]}}]}")));
        events.addAll(translator.translate(frame(
                "{\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,"
                        + "\"function\":{\"arguments\":\"\\\"a.txt\\\"}\"}}]}}]}")));
        events.addAll(translator.translate(frame("{\"choices\":[{\"delta\":{},\"finish_reason\":\"tool_calls\"}]}")));
        events.addAll(translator.translate(frame("[DONE]")));

        assertThat(events).extracting(event -> event.getClass().getSimpleName())
                .contains("ToolInputStarted", "ToolInputDelta", "ToolInputEnded", "ToolCallRequested");
        ModelEvent.ToolCallRequested call = (ModelEvent.ToolCallRequested) events.stream()
                .filter(ModelEvent.ToolCallRequested.class::isInstance).findFirst().orElseThrow();
        assertThat(call.name().value()).isEqualTo("read");
        assertThat(call.input()).isEqualTo(de.augmentia.oc.engine.core.json.Json.parse("{\"path\":\"a.txt\"}")
                .valueOrNull());
    }

    private static SseReader.SseFrame frame(String data) {
        return new SseReader.SseFrame("message", data);
    }
}
