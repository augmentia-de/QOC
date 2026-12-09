package de.augmentia.qoc.runtime.spring.feature;

import de.augmentia.oc.engine.core.eval.ToolCallLeak;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.ai.agent.Feature;
import org.springframework.ai.agent.RunException;
import org.springframework.ai.agent.model.ModelCallInterceptor;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;

/**
 * Detects native tool-call markup leaked into the assistant text channel
 * (QOC {@link ToolCallLeak}) and retries the model call once. A second leak
 * fails the run instead of returning markup as the final answer.
 */
public final class ToolCallLeakFeature implements Feature {

    private final int retries;

    public ToolCallLeakFeature() {
        this(1);
    }

    public ToolCallLeakFeature(int retries) {
        if (retries < 0) throw new IllegalArgumentException("retries must not be negative");
        this.retries = retries;
    }

    @Override
    public void install(ExecutionPipeline.Builder pipeline) {
        pipeline.installInterceptor((ModelCallInterceptor) this::aroundModelCall);
    }

    private ChatResponse aroundModelCall(ModelCallInterceptor.Joinpoint jp, Prompt prompt,
            org.springframework.ai.agent.ExecutionContext context) {
        ChatResponse response = jp.proceed(prompt, context);
        for (int attempt = 0; attempt < retries && leaks(response); attempt++) {
            response = jp.proceed(prompt, context);
        }
        if (leaks(response)) {
            throw new RunException(context.getRunId(), new IllegalStateException(
                    "provider returned tool-call markup as text; no structured tool call"));
        }
        return response;
    }

    private boolean leaks(ChatResponse response) {
        if (response == null || response.hasToolCalls() || response.getResult() == null) {
            return false;
        }
        return ToolCallLeak.contains(response.getResult().getOutput().getText());
    }
}
