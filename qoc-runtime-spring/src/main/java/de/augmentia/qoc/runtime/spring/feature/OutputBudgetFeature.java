package de.augmentia.qoc.runtime.spring.feature;

import de.augmentia.oc.engine.core.eval.OutputBudget;
import de.augmentia.oc.engine.core.model.Option;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.ai.agent.Feature;
import org.springframework.ai.agent.model.ModelCallInterceptor;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;

/**
 * Caps the output tokens of every model call with the QOC
 * {@link OutputBudget} formula, so the context window is not overrun.
 */
public final class OutputBudgetFeature implements Feature {

    private final int outputLimit;
    private final int contextLimit;
    private final boolean compaction;

    public OutputBudgetFeature(int outputLimit, int contextLimit) {
        this(outputLimit, contextLimit, false);
    }

    public OutputBudgetFeature(int outputLimit, int contextLimit, boolean compaction) {
        this.outputLimit = outputLimit;
        this.contextLimit = contextLimit;
        this.compaction = compaction;
    }

    @Override
    public void install(ExecutionPipeline.Builder pipeline) {
        pipeline.installInterceptor((ModelCallInterceptor) this::aroundModelCall);
    }

    private ChatResponse aroundModelCall(ModelCallInterceptor.Joinpoint jp, Prompt prompt,
            ExecutionContext context) {
        long estimated = estimate(prompt);
        int budget = OutputBudget.compute(outputLimit, contextLimit, Option.none(), estimated, compaction);
        var options = prompt.getOptions() == null
                ? org.springframework.ai.chat.prompt.ChatOptions.builder().maxTokens(budget).build()
                : prompt.getOptions().mutate().maxTokens(budget).build();
        Prompt bounded = prompt.mutate().chatOptions(options).build();
        return jp.proceed(bounded, context);
    }

    /** Rough prompt size: characters of every message text divided by 4. */
    static long estimate(Prompt prompt) {
        long characters = 0;
        for (Message message : prompt.getInstructions()) {
            String text = message.getText();
            if (text != null) characters += text.length();
        }
        return characters / 4;
    }
}
