package de.augmentia.qoc.runtime.spring.feature;

import de.augmentia.oc.engine.adapter.time.SystemClock;
import de.augmentia.oc.engine.core.eval.PermissionDecision;
import de.augmentia.oc.engine.core.eval.TurnPolicy;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.testing.InMemoryClaims;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.Feature;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.ai.agent.RunException;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.ai.agent.model.ModelCallInterceptor;
import org.springframework.ai.agent.tools.ToolCallInterceptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class QocFeaturesTest {

    private final RunIdentification runId = RunIdentification.random();

    private ExecutionContext context(ExecutionPipeline pipeline) {
        return ExecutionContext.root(runId, pipeline);
    }

    private static ExecutionPipeline pipeline(Feature... features) {
        ExecutionPipeline.Builder builder = ExecutionPipeline.builder();
        for (Feature feature : features) feature.install(builder);
        return builder.build();
    }

    // ------------------------------------------------------------------
    // ClaimFeature
    // ------------------------------------------------------------------

    @Test
    void claimIsExclusiveAndReleasedAtTheEnd() {
        InMemoryClaims claims = new InMemoryClaims();
        ClaimFeature feature = new ClaimFeature(claims, new SystemClock());
        ExecutionContext context = context(pipeline(feature));

        feature.onRunStart(context);
        assertThat(context.getAttribute(ClaimFeature.CLAIM)).isNotNull();
        assertThat(claims.open()).hasSize(1);

        ClaimFeature second = new ClaimFeature(claims, new SystemClock());
        assertThatThrownBy(() -> second.onRunStart(context)).isInstanceOf(RunException.class);

        feature.onRunCompletion("done", context);
        assertThat(claims.open()).isEmpty();
        second.onRunStart(ExecutionContext.root(runId, pipeline(second)));
        assertThat(claims.open()).hasSize(1);
    }

    // ------------------------------------------------------------------
    // TurnBudgetFeature
    // ------------------------------------------------------------------

    @Test
    void turnBudgetAsksForAnAnswerAndThenFails() {
        TurnBudgetFeature feature = new TurnBudgetFeature(new TurnPolicy(3, 100, 0,
                java.time.Duration.ofMinutes(1)));
        ExecutionContext context = context(pipeline(feature));
        feature.onRunStart(context);

        feature.onTurnProgress("turn-1", context);
        assertThat(context.getAttribute(TurnBudgetFeature.ANSWER_NOW)).isNull();

        feature.onTurnProgress("turn-2", context);
        assertThat(context.getAttribute(TurnBudgetFeature.ANSWER_NOW)).isTrue();

        assertThatThrownBy(() -> feature.onTurnProgress("turn-3", context))
                .isInstanceOf(RunException.class)
                .hasMessageContaining("turn budget");
    }

    @Test
    void turnBudgetCountsToolCalls() {
        TurnBudgetFeature feature = new TurnBudgetFeature(new TurnPolicy(10, 3, 0,
                java.time.Duration.ofMinutes(1)));
        ExecutionContext context = context(pipeline(feature));
        feature.onRunStart(context);
        ToolCallInterceptor.Joinpoint jp = (name, args, ctx) -> "ok";
        ToolCallInterceptor.Joinpoint tools = context.getPipeline().intercept(ToolCallInterceptor.class, jp);

        tools.proceed("shell", "{}", context);
        tools.proceed("shell", "{}", context);
        feature.onTurnProgress("turn-1", context);

        assertThat(context.getAttribute(TurnBudgetFeature.ANSWER_NOW)).isTrue();
    }

    // ------------------------------------------------------------------
    // ToolCallLeakFeature
    // ------------------------------------------------------------------

    @Test
    void toolCallLeakIsRetriedAndThenFails() {
        AtomicInteger calls = new AtomicInteger();
        ChatResponse leaked = response("<|DSML|invoke name=\"shell\"><|DSML|parameter name=\"command\">ls");
        ModelCallInterceptor.Joinpoint jp = (prompt, context) -> {
            calls.incrementAndGet();
            return leaked;
        };
        ExecutionContext context = context(pipeline(new ToolCallLeakFeature()));
        ModelCallInterceptor.Joinpoint interceptor = context.getPipeline()
                .intercept(ModelCallInterceptor.class, jp);

        assertThatThrownBy(() -> interceptor.proceed(new Prompt("hi"), context))
                .isInstanceOf(RunException.class)
                .hasMessageContaining("markup");
        assertThat(calls).hasValue(2);
    }

    @Test
    void cleanTextIsNotRetried() {
        AtomicInteger calls = new AtomicInteger();
        ModelCallInterceptor.Joinpoint jp = (prompt, context) -> {
            calls.incrementAndGet();
            return response("plain answer");
        };
        ExecutionContext context = context(pipeline(new ToolCallLeakFeature()));

        ChatResponse result = context.getPipeline()
                .intercept(ModelCallInterceptor.class, jp)
                .proceed(new Prompt("hi"), context);

        assertThat(result.getResult().getOutput().getText()).isEqualTo("plain answer");
        assertThat(calls).hasValue(1);
    }

    // ------------------------------------------------------------------
    // OutputBoundingFeature
    // ------------------------------------------------------------------

    @Test
    void oversizedToolOutputIsBoundedAndStored(@TempDir Path directory) throws Exception {
        String big = String.join("\n",
                java.util.stream.IntStream.range(0, 5_000).mapToObj(i -> "line " + i).toList());
        ToolCallInterceptor.Joinpoint jp = (name, args, context) -> big;
        ExecutionContext context = context(pipeline(new OutputBoundingFeature(directory)));
        ToolCallInterceptor.Joinpoint interceptor = context.getPipeline()
                .intercept(ToolCallInterceptor.class, jp);

        String bounded = interceptor.proceed("shell", "{}", context);

        assertThat(bounded).contains("full output saved to").contains("of 5000");
        assertThat(bounded).doesNotContain("line 4999");
        try (var files = Files.list(directory)) {
            Path artifact = files.findFirst().orElseThrow();
            assertThat(Files.readString(artifact)).isEqualTo(big);
        }
    }

    @Test
    void smallToolOutputIsUnchanged() {
        ToolCallInterceptor.Joinpoint jp = (name, args, context) -> "small";
        ExecutionContext context = context(pipeline(new OutputBoundingFeature(Path.of("target/unused"))));

        assertThat(context.getPipeline().intercept(ToolCallInterceptor.class, jp)
                .proceed("shell", "{}", context)).isEqualTo("small");
    }

    // ------------------------------------------------------------------
    // OutputBudgetFeature
    // ------------------------------------------------------------------

    @Test
    void outputBudgetCapsTheModelCall() {
        AtomicReference<Prompt> seen = new AtomicReference<>();
        ModelCallInterceptor.Joinpoint jp = (prompt, context) -> {
            seen.set(prompt);
            return response("ok");
        };
        ExecutionContext context = context(pipeline(new OutputBudgetFeature(32_000, 8_192)));

        context.getPipeline().intercept(ModelCallInterceptor.class, jp)
                .proceed(new Prompt("x".repeat(4_000)), context);

        assertThat(seen.get().getOptions().getMaxTokens()).isNotNull();
        assertThat(seen.get().getOptions().getMaxTokens()).isLessThanOrEqualTo(32_000);
    }

    // ------------------------------------------------------------------
    // PermissionGateFeature
    // ------------------------------------------------------------------

    @Test
    void allowedToolProceeds() {
        PermissionGateFeature feature = new PermissionGateFeature(
                (name, args, context) -> new PermissionDecision.Allowed(Option.none()));
        ToolCallInterceptor.Joinpoint jp = (name, args, context) -> "ok";
        ExecutionContext context = context(pipeline(feature));

        assertThat(context.getPipeline()
                .intercept(ToolCallInterceptor.class, jp)
                .proceed("shell", "{}", context)).isEqualTo("ok");
    }

    @Test
    void askInterruptsTheRun() {
        PermissionGateFeature feature = new PermissionGateFeature(
                (name, args, context) -> new PermissionDecision.Ask(Option.some("run rm?")));
        ToolCallInterceptor.Joinpoint jp = (name, args, context) -> "ok";
        ExecutionContext context = context(pipeline(feature));

        assertThatThrownBy(() -> context.getPipeline()
                .intercept(ToolCallInterceptor.class, jp)
                .proceed("shell", "{\"command\":\"rm -rf /\"}", context))
                .isInstanceOf(InteractionRequiredException.class)
                .satisfies(e -> assertThat(((InteractionRequiredException) e).getPayload())
                        .isInstanceOf(PermissionGateFeature.ToolApprovalRequest.class));
    }

    @Test
    void denyFailsTheRun() {
        PermissionGateFeature feature = new PermissionGateFeature(
                (name, args, context) -> new PermissionDecision.Denied("blocked", java.util.List.of()));
        ToolCallInterceptor.Joinpoint jp = (name, args, context) -> "ok";
        ExecutionContext context = context(pipeline(feature));

        assertThatThrownBy(() -> context.getPipeline()
                .intercept(ToolCallInterceptor.class, jp)
                .proceed("shell", "{}", context))
                .isInstanceOf(RunException.class);
    }

    private static ChatResponse response(String text) {
        return new ChatResponse(java.util.List.of(
                new Generation(new AssistantMessage(text))));
    }
}
