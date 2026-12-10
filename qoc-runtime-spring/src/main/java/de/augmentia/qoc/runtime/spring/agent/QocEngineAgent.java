package de.augmentia.qoc.runtime.spring.agent;

import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.qoc.runtime.spring.feature.QocRunSessions;
import org.springframework.ai.agent.AbstractAgent;
import org.springframework.ai.agent.AbstractAgentBuilder;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.ai.agent.ResumeState;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.core.ParameterizedTypeReference;

/**
 * QOC engine as a Spring AI Agent: the keystone that lets the spring-ai-agent
 * features (turn budget, claim, HITL, checkpoint) apply to QOC runs.
 *
 * <p>The agent is deliberately thin: it maps the Spring run identification to a
 * QOC {@link SessionId}, delegates the turn to a {@link Runtime} (implemented
 * over the QOC engine in the host), forwards token usage and turns a QOC pause
 * into an {@link InteractionRequiredException} with the approval payload.</p>
 */
public final class QocEngineAgent extends AbstractAgent<String, String> {

    /** One QOC turn. */
    public record Turn(String text, long inputTokens, long outputTokens, Pause pause) {
        public Turn {
            if (text == null) text = "";
            if (inputTokens < 0) inputTokens = 0;
            if (outputTokens < 0) outputTokens = 0;
        }

        public static Turn completed(String text, long inputTokens, long outputTokens) {
            return new Turn(text, inputTokens, outputTokens, null);
        }

        /** A turn that stopped for a human decision. */
        public record Pause(String approvalId, String approvalUrl, String message) {
            public Pause {
                if (approvalId == null) approvalId = "";
                if (approvalUrl == null) approvalUrl = "";
                if (message == null) message = "";
            }
        }
    }

    /** The QOC turn execution behind the agent. */
    public interface Runtime {
        Turn run(SessionId session, String input);

        Turn resume(SessionId session, String answer);
    }

    private final Runtime runtime;

    private QocEngineAgent(Builder builder) {
        super(builder, ParameterizedTypeReference.forType(String.class),
                ParameterizedTypeReference.forType(String.class));
        this.runtime = builder.runtime;
    }

    public static Builder builder(Runtime runtime) {
        return new Builder(runtime);
    }

    @Override
    protected String execute(String input, ExecutionContext context) {
        return finish(this.runtime.run(QocRunSessions.of(context.getRunId()), input == null ? "" : input), context);
    }

    @Override
    protected String resume(ExecutionContext context) {
        context.restoreResumeState(ResumeState.class);
        Object answer = context.consumeResumeValue(ParameterizedTypeReference.forType(Object.class));
        return finish(this.runtime.resume(QocRunSessions.of(context.getRunId()),
                answer == null ? "" : String.valueOf(answer)), context);
    }

    private static String finish(Turn turn, ExecutionContext context) {
        context.addToUsage(new DefaultUsage((int) turn.inputTokens(), (int) turn.outputTokens()));
        if (turn.pause() != null) {
            throw new InteractionRequiredException(turn.pause(), context.getRunId(), context.getPath());
        }
        return turn.text();
    }

    /** Builder for {@link QocEngineAgent}. */
    public static final class Builder extends AbstractAgentBuilder<Builder> {

        private final Runtime runtime;

        private Builder(Runtime runtime) {
            if (runtime == null) throw new IllegalArgumentException("runtime must not be null");
            this.runtime = runtime;
        }

        @Override
        protected Builder self() {
            return this;
        }

        public QocEngineAgent build() {
            return new QocEngineAgent(this);
        }
    }
}
