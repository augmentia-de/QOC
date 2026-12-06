package de.augmentia.oc.engine.runtime.provider.client;

import de.augmentia.oc.engine.core.contract.provider.FailureKind;
import de.augmentia.oc.engine.core.contract.provider.InvalidOutputClassification;
import de.augmentia.oc.engine.core.contract.provider.InvalidRequestClassification;
import de.augmentia.oc.engine.core.contract.provider.ModelEvent;
import de.augmentia.oc.engine.core.contract.provider.OutcomePayload;
import de.augmentia.oc.engine.core.contract.provider.TransportDelivery;
import de.augmentia.oc.engine.core.contract.provider.TransportOperation;
import de.augmentia.oc.engine.core.model.CallId;
import de.augmentia.oc.engine.core.model.FinishReason;
import de.augmentia.oc.engine.core.model.ToolName;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JsonEventTranslatorTest {

    private final JsonEventTranslator translator = new JsonEventTranslator();

    @Test
    void nullFrameThrows() {
        assertThatThrownBy(() -> translator.translate(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void emptyAndDoneFramesAreIgnored() {
        assertThat(translate("")).isEmpty();
        assertThat(translate("   ")).isEmpty();
        assertThat(translate("[DONE]")).isEmpty();
    }

    @Test
    void malformedJsonBecomesInvalidOutput() {
        ModelEvent.ProviderFailed failed = failed("{not json");
        assertThat(failed.kind()).isInstanceOf(FailureKind.InvalidOutput.class);
    }

    @Test
    void missingOrUnknownTypeBecomesInvalidOutput() {
        assertThat(failed("5").message()).contains("event without type");
        assertThat(failed("{\"x\":1}").kind()).isInstanceOf(FailureKind.InvalidOutput.class);
        assertThat(failed("{\"type\":\"unknown\"}").kind()).isInstanceOf(FailureKind.InvalidOutput.class);
    }

    @Test
    void translatesTextAndReasoningEvents() {
        assertThat(translate("{\"type\":\"text.started\",\"blockId\":\"b1\"}"))
                .containsExactly(new ModelEvent.TextStarted("b1"));
        assertThat(translate("{\"type\":\"text.delta\",\"blockId\":\"b1\",\"text\":\"hi\"}"))
                .containsExactly(new ModelEvent.TextDelta("b1", "hi"));
        assertThat(translate("{\"type\":\"text.ended\",\"blockId\":\"b1\",\"text\":\"hi\"}"))
                .containsExactly(new ModelEvent.TextEnded("b1", "hi"));
        assertThat(translate("{\"type\":\"reasoning.started\",\"blockId\":\"r1\"}"))
                .containsExactly(new ModelEvent.ReasoningStarted("r1"));
        assertThat(translate("{\"type\":\"reasoning.delta\",\"blockId\":\"r1\",\"text\":\"why\"}"))
                .containsExactly(new ModelEvent.ReasoningDelta("r1", "why"));
        assertThat(translate("{\"type\":\"reasoning.ended\",\"blockId\":\"r1\",\"text\":\"why\"}"))
                .containsExactly(new ModelEvent.ReasoningEnded("r1", "why"));
    }

    @Test
    void translatesToolInputAndCallEvents() {
        String callId = CallId.create().value();

        assertThat(translate("{\"type\":\"tool.input.started\",\"callId\":\"" + callId + "\",\"name\":\"read\"}"))
                .containsExactly(new ModelEvent.ToolInputStarted(CallId.parse(callId), new ToolName("read")));
        assertThat(translate("{\"type\":\"tool.input.delta\",\"callId\":\"" + callId + "\",\"text\":\"{\"}"))
                .containsExactly(new ModelEvent.ToolInputDelta(CallId.parse(callId), "{"));
        assertThat(translate("{\"type\":\"tool.input.ended\",\"callId\":\"" + callId + "\",\"text\":\"{}\"}"))
                .containsExactly(new ModelEvent.ToolInputEnded(CallId.parse(callId), "{}"));
        assertThat(translate("{\"type\":\"tool.failed\",\"callId\":\"" + callId + "\",\"text\":\"boom\"}"))
                .containsExactly(new ModelEvent.ToolFailed(CallId.parse(callId), "boom"));
        assertThat(translate("{\"type\":\"tool.call\",\"callId\":\"" + callId + "\",\"name\":\"read\",\"input\":{}}"))
                .containsExactly(new ModelEvent.ToolCallRequested(CallId.parse(callId), new ToolName("read"),
                        de.augmentia.oc.engine.core.json.Json.parse("{}").valueOrNull()));
    }

    @Test
    void translatesToolResults() {
        String callId = CallId.create().value();
        ModelEvent.ToolResultProvided json = (ModelEvent.ToolResultProvided) translate(
                "{\"type\":\"tool.result\",\"callId\":\"" + callId + "\",\"providerExecuted\":true,"
                        + "\"outcome\":{\"type\":\"json\",\"value\":{\"a\":1}}}").getFirst();
        assertThat(json.callId()).isEqualTo(CallId.parse(callId));
        assertThat(json.providerExecuted()).isTrue();
        assertThat(json.outcome()).isInstanceOf(OutcomePayload.Json.class);

        ModelEvent.ToolResultProvided content = (ModelEvent.ToolResultProvided) translate(
                "{\"type\":\"tool.result\",\"callId\":\"" + callId + "\",\"outcome\":{\"type\":\"content\"}}")
                .getFirst();
        assertThat(content.outcome()).isInstanceOf(OutcomePayload.Content.class);
        assertThat(content.providerExecuted()).isFalse();

        ModelEvent.ToolResultProvided text = (ModelEvent.ToolResultProvided) translate(
                "{\"type\":\"tool.result\",\"callId\":\"" + callId + "\",\"outcome\":{\"type\":\"text\",\"text\":\"ok\"}}")
                .getFirst();
        assertThat(((OutcomePayload.Text) text.outcome()).text()).isEqualTo("ok");

        ModelEvent.ToolResultProvided fallback = (ModelEvent.ToolResultProvided) translate(
                "{\"type\":\"tool.result\",\"callId\":\"" + callId + "\",\"outcome\":5}").getFirst();
        assertThat(((OutcomePayload.Text) fallback.outcome()).text()).isEmpty();
    }

    @Test
    void translatesFinishedWithUsage() {
        ModelEvent.Finished finished = (ModelEvent.Finished) translate(
                "{\"type\":\"finished\",\"reason\":\"normal\",\"usage\":{\"input\":3,\"output\":4}}").getFirst();
        assertThat(finished.reason()).isEqualTo(FinishReason.NORMAL);
        assertThat(finished.usage().total()).isEqualTo(7);
    }

    @Test
    void mapsAllFinishReasons() {
        assertThat(finishedReason("length")).isEqualTo(FinishReason.LENGTH_LIMIT);
        assertThat(finishedReason("content_filter")).isEqualTo(FinishReason.CONTENT_FILTER);
        assertThat(finishedReason("aborted")).isEqualTo(FinishReason.ABORTED);
        assertThat(finishedReason("weird")).isEqualTo(FinishReason.UNKNOWN);
        assertThat(finishedReason("")).isEqualTo(FinishReason.UNKNOWN);
    }

    @Test
    void usageFallsBackToZeroAndClampsNegativeNumbers() {
        ModelEvent.Finished negative = (ModelEvent.Finished) translate(
                "{\"type\":\"finished\",\"reason\":\"normal\",\"usage\":{\"input\":-3,\"output\":-1}}").getFirst();
        assertThat(negative.usage().total()).isZero();

        ModelEvent.Finished nonObject = (ModelEvent.Finished) translate(
                "{\"type\":\"finished\",\"reason\":\"normal\",\"usage\":5}").getFirst();
        assertThat(nonObject.usage().total()).isZero();

        ModelEvent.Finished missing = (ModelEvent.Finished) translate(
                "{\"type\":\"finished\",\"reason\":\"normal\"}").getFirst();
        assertThat(missing.usage().total()).isZero();
    }

    @Test
    void translatesProviderFailureWithKind() {
        ModelEvent.ProviderFailed failed = (ModelEvent.ProviderFailed) translate(
                "{\"type\":\"provider.failed\",\"kind\":\"rate_limited\",\"message\":\"slow\",\"status\":429,"
                        + "\"retryAfter\":1000}").getFirst();
        assertThat(failed.kind()).isInstanceOf(FailureKind.RateLimited.class);
        assertThat(failed.status().orElse(0)).isEqualTo(429);
        assertThat(failed.retryAfter().orElseThrow().toMillis()).isEqualTo(1000);
    }

    @Test
    void mapsRateLimitedAndProviderInternalWithRetryAfter() {
        FailureKind.RateLimited rate = (FailureKind.RateLimited) kind(
                "{\"type\":\"provider.failed\",\"kind\":\"rate_limited\",\"retryAfter\":1500}");
        assertThat(rate.retryAfter().orElseThrow()).isEqualTo(Duration.ofMillis(1500));

        FailureKind.ProviderInternal internal = (FailureKind.ProviderInternal) kind(
                "{\"type\":\"provider.failed\",\"kind\":\"provider_internal\"}");
        assertThat(internal.retryAfter().isEmpty()).isTrue();
    }

    @Test
    void mapsTransportVariants() {
        FailureKind.Transport accepted = (FailureKind.Transport) kind(
                "{\"type\":\"provider.failed\",\"kind\":\"transport\",\"delivery\":\"accepted\","
                        + "\"operation\":\"read\",\"code\":\"ECONN\"}");
        assertThat(accepted.delivery()).isEqualTo(TransportDelivery.ACCEPTED);
        assertThat(accepted.operation()).isEqualTo(TransportOperation.READ);
        assertThat(accepted.code()).isEqualTo("ECONN");

        FailureKind.Transport rejected = (FailureKind.Transport) kind(
                "{\"type\":\"provider.failed\",\"kind\":\"transport\",\"delivery\":\"rejected\"}");
        assertThat(rejected.delivery()).isEqualTo(TransportDelivery.REJECTED);
        assertThat(rejected.operation()).isEqualTo(TransportOperation.SEND);
        assertThat(rejected.code()).isEmpty();

        FailureKind.Transport unknown = (FailureKind.Transport) kind(
                "{\"type\":\"provider.failed\",\"kind\":\"transport\",\"delivery\":\"else\",\"operation\":\"other\"}");
        assertThat(unknown.delivery()).isEqualTo(TransportDelivery.UNSENT);
        assertThat(unknown.operation()).isEqualTo(TransportOperation.SEND);
    }

    @Test
    void mapsInvalidOutputAndInvalidRequestClassifications() {
        FailureKind.InvalidOutput incomplete = (FailureKind.InvalidOutput) kind(
                "{\"type\":\"provider.failed\",\"kind\":\"invalid_output\",\"classification\":\"incomplete_stream\"}");
        assertThat(incomplete.classification()).isEqualTo(InvalidOutputClassification.INCOMPLETE_STREAM);

        FailureKind.InvalidOutput unknown = (FailureKind.InvalidOutput) kind(
                "{\"type\":\"provider.failed\",\"kind\":\"invalid_output\"}");
        assertThat(unknown.classification()).isEqualTo(InvalidOutputClassification.UNKNOWN);

        FailureKind.InvalidRequest overflow = (FailureKind.InvalidRequest) kind(
                "{\"type\":\"provider.failed\",\"kind\":\"invalid_request\",\"classification\":\"context_overflow\"}");
        assertThat(overflow.classification()).isEqualTo(InvalidRequestClassification.CONTEXT_OVERFLOW);

        FailureKind.InvalidRequest other = (FailureKind.InvalidRequest) kind(
                "{\"type\":\"provider.failed\",\"kind\":\"invalid_request\"}");
        assertThat(other.classification()).isEqualTo(InvalidRequestClassification.OTHER);
    }

    @Test
    void mapsAuthenticationQuotaAndContentPolicyHints() {
        FailureKind.Authentication auth = (FailureKind.Authentication) kind(
                "{\"type\":\"provider.failed\",\"kind\":\"authentication\",\"hint\":\"check key\"}");
        assertThat(auth.hint().orElseThrow()).isEqualTo("check key");
        assertThat(((FailureKind.Authentication) kind(
                "{\"type\":\"provider.failed\",\"kind\":\"authentication\"}")).hint().isEmpty()).isTrue();

        FailureKind.QuotaExceeded quota = (FailureKind.QuotaExceeded) kind(
                "{\"type\":\"provider.failed\",\"kind\":\"quota_exceeded\",\"hint\":\"wait\"}");
        assertThat(quota.hint().orElseThrow()).isEqualTo("wait");

        assertThat(kind("{\"type\":\"provider.failed\",\"kind\":\"content_policy\"}"))
                .isInstanceOf(FailureKind.ContentPolicy.class);
    }

    @Test
    void mapsRemainingFailureKinds() {
        FailureKind.UnsupportedOperation unsupported = (FailureKind.UnsupportedOperation) kind(
                "{\"type\":\"provider.failed\",\"kind\":\"unsupported_operation\",\"operation\":\"audio\"}");
        assertThat(unsupported.operation()).isEqualTo("audio");
        assertThat(((FailureKind.UnsupportedOperation) kind(
                "{\"type\":\"provider.failed\",\"kind\":\"unsupported_operation\"}")).operation()).isEmpty();

        assertThat(kind("{\"type\":\"provider.failed\",\"kind\":\"no_route\"}"))
                .isInstanceOf(FailureKind.NoRoute.class);
        assertThat(kind("{\"type\":\"provider.failed\",\"kind\":\"unknown_provider\"}"))
                .isInstanceOf(FailureKind.UnknownProvider.class);
        assertThat(kind("{\"type\":\"provider.failed\",\"kind\":\"timeout\"}"))
                .isInstanceOf(FailureKind.Timeout.class);
    }

    @Test
    void unknownOrMissingKindFallsBackToInvalidOutput() {
        assertThat(kind("{\"type\":\"provider.failed\",\"kind\":\"something_new\"}"))
                .isInstanceOf(FailureKind.InvalidOutput.class);
        assertThat(kind("{\"type\":\"provider.failed\"}"))
                .isInstanceOf(FailureKind.InvalidOutput.class);
    }

    @Test
    void missingTextFieldsBecomeEmptyStrings() {
        assertThat(translate("{\"type\":\"text.delta\",\"blockId\":\"b\"}"))
                .containsExactly(new ModelEvent.TextDelta("b", ""));
        assertThat(translate("{\"type\":\"text.started\"}"))
                .containsExactly(new ModelEvent.TextStarted(null));
    }

    @Test
    void missingCallIdAndNameAreReportedAsMalformed() {
        ModelEvent.ProviderFailed missingId = failed("{\"type\":\"tool.call\",\"name\":\"read\",\"input\":{}}");
        assertThat(missingId.message()).contains("missing callId");
        assertThat(missingId.kind()).isInstanceOf(FailureKind.InvalidOutput.class);

        ModelEvent.ProviderFailed missingName = failed(
                "{\"type\":\"tool.input.started\",\"callId\":\"" + CallId.create().value() + "\"}");
        assertThat(missingName.kind()).isInstanceOf(FailureKind.InvalidOutput.class);
    }

    @Test
    void malformedCallIdBecomesInvalidOutput() {
        assertThat(failed("{\"type\":\"tool.call\",\"callId\":\"nope\",\"name\":\"read\",\"input\":{}}").kind())
                .isInstanceOf(FailureKind.InvalidOutput.class);
    }

    private List<ModelEvent> translate(String json) {
        return translator.translate(new SseReader.SseFrame("message", json));
    }

    private ModelEvent.ProviderFailed failed(String json) {
        List<ModelEvent> events = translate(json);
        assertThat(events).hasSize(1);
        assertThat(events.getFirst()).isInstanceOf(ModelEvent.ProviderFailed.class);
        return (ModelEvent.ProviderFailed) events.getFirst();
    }

    private FailureKind kind(String json) {
        return failed(json).kind();
    }

    private FinishReason finishedReason(String reason) {
        String json = reason.isEmpty()
                ? "{\"type\":\"finished\"}"
                : "{\"type\":\"finished\",\"reason\":\"" + reason + "\"}";
        return ((ModelEvent.Finished) translate(json).getFirst()).reason();
    }
}
