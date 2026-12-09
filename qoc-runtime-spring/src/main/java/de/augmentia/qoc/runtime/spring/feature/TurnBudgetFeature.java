package de.augmentia.qoc.runtime.spring.feature;

import de.augmentia.oc.engine.core.eval.TurnPolicy;
import de.augmentia.oc.engine.core.model.TokenCount;
import org.springframework.ai.agent.AttributeKey;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.ai.agent.Feature;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.ai.agent.RunException;
import org.springframework.ai.agent.RunHook;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.ai.agent.chatclient.TurnHook;
import org.springframework.ai.agent.model.ModelCallInterceptor;
import org.springframework.ai.agent.tools.ToolCallInterceptor;
import org.springframework.ai.chat.metadata.Usage;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Bounds an agent turn with the QOC {@link TurnPolicy}: steps (tool rounds),
 * tool calls, tokens and wall time.
 *
 * <p>When the policy says {@code ANSWER_NOW}, the next model call gets an
 * instruction to answer without further tools. When it says {@code FAIL_TURN},
 * the run fails with a {@link RunException}. The counters live per run and are
 * dropped when the run ends.</p>
 */
public final class TurnBudgetFeature implements Feature, RunHook, TurnHook {

    /** Set once the turn policy asks for a final answer. */
    public static final AttributeKey<Boolean> ANSWER_NOW = AttributeKey.of("qoc.turn.answer-now", Boolean.class);

    /** The instruction appended when {@link #ANSWER_NOW} is set. */
    public static final String ANSWER_NOW_INSTRUCTION =
            "You have reached the turn budget. Do not call any more tools. Answer with what you have.";

    private final TurnPolicy policy;
    private final Map<RunIdentification, State> states = new ConcurrentHashMap<>();

    public TurnBudgetFeature(TurnPolicy policy) {
        if (policy == null) throw new IllegalArgumentException("policy must not be null");
        this.policy = policy;
    }

    public TurnPolicy policy() {
        return policy;
    }

    @Override
    public void install(ExecutionPipeline.Builder pipeline) {
        pipeline.installHook(this);
        pipeline.installInterceptor((ToolCallInterceptor) (jp, name, arguments, context) -> {
            state(context.getRunId()).toolCalls.incrementAndGet();
            return jp.proceed(name, arguments, context);
        });
        pipeline.installInterceptor((ModelCallInterceptor) (jp, prompt, context) ->
                Boolean.TRUE.equals(context.getAttribute(ANSWER_NOW))
                        ? jp.proceed(prompt.augmentSystemMessage(ANSWER_NOW_INSTRUCTION), context)
                        : jp.proceed(prompt, context));
    }

    @Override
    public void onRunStart(ExecutionContext context) {
        states.putIfAbsent(context.getRunId(), new State());
    }

    @Override
    public void onTurnProgress(String step, ExecutionContext context) {
        State state = state(context.getRunId());
        int turns = state.turns.incrementAndGet();
        TokenCount tokens = tokens(context.getUsage());
        Duration elapsed = Duration.ofNanos(System.nanoTime() - state.startNanos);
        TurnPolicy.Decision decision = policy.decide(turns, state.toolCalls.get(), tokens, elapsed);
        switch (decision) {
            case FAIL_TURN -> throw new RunException(context.getRunId(),
                    new IllegalStateException("turn budget exhausted after " + turns + " turns"));
            case ANSWER_NOW -> {
                if (context.getAttribute(ANSWER_NOW) == null) {
                    context.setAttribute(ANSWER_NOW, true);
                }
            }
            case CONTINUE -> {
            }
        }
    }

    @Override
    public void onRunCompletion(Object output, ExecutionContext context) {
        states.remove(context.getRunId());
    }

    @Override
    public void onRunFailure(RunException error, ExecutionContext context) {
        states.remove(context.getRunId());
    }

    @Override
    public void onRunInterruption(InteractionRequiredException interruption, ExecutionContext context) {
        states.remove(context.getRunId());
    }

    private State state(RunIdentification runId) {
        return states.computeIfAbsent(runId, ignored -> new State());
    }

    private static TokenCount tokens(Usage usage) {
        if (usage == null) return TokenCount.zero();
        int input = usage.getPromptTokens() == null ? 0 : usage.getPromptTokens();
        int output = usage.getCompletionTokens() == null ? 0 : usage.getCompletionTokens();
        return TokenCount.of(input, output);
    }

    private static final class State {
        final AtomicInteger turns = new AtomicInteger();
        final AtomicInteger toolCalls = new AtomicInteger();
        final long startNanos = System.nanoTime();
    }
}
