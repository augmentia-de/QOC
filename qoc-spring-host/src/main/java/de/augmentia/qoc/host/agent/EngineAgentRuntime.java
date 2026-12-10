package de.augmentia.qoc.host.agent;

import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.http.Engine;
import de.augmentia.qoc.runtime.spring.agent.QocEngineAgent;

/**
 * {@link QocEngineAgent.Runtime} over the QOC {@link Engine} facade.
 *
 * <p>A paused turn becomes a {@link QocEngineAgent.Turn.Pause}, which the agent
 * turns into an {@code InteractionRequiredException} carrying the approval
 * identity. A busy, refused, failed or cancelled turn is an exception: the
 * agent run cannot continue.</p>
 */
public final class EngineAgentRuntime implements QocEngineAgent.Runtime {

    private final Engine engine;

    public EngineAgentRuntime(Engine engine) {
        if (engine == null) throw new IllegalArgumentException("engine must not be null");
        this.engine = engine;
    }

    @Override
    public QocEngineAgent.Turn run(SessionId session, String input) {
        return toTurn(this.engine.prompt(session, input));
    }

    @Override
    public QocEngineAgent.Turn resume(SessionId session, String answer) {
        // The QOC pause is resolved through the approval reply; the resumed
        // prompt carries the human answer as the next input.
        return toTurn(this.engine.prompt(session, answer));
    }

    private static QocEngineAgent.Turn toTurn(Engine.PromptResult result) {
        return switch (result.outcome()) {
            case Engine.TurnOutcome.Completed completed -> QocEngineAgent.Turn.completed(
                    completed.text(), completed.inputTokens(), completed.outputTokens());
            case Engine.TurnOutcome.Paused paused -> new QocEngineAgent.Turn("", 0, 0,
                    new QocEngineAgent.Turn.Pause(paused.approvalId(), paused.approvalUrl(),
                            paused.message()));
            case Engine.TurnOutcome.Busy busy ->
                    throw new IllegalStateException("session is busy: " + busy.message());
            case Engine.TurnOutcome.Refused refused ->
                    throw new IllegalStateException("turn refused: " + refused.reason()
                            + (refused.detail() == null ? "" : " (" + refused.detail() + ")"));
            case Engine.TurnOutcome.Failed failed ->
                    throw new IllegalStateException("turn failed: " + failed.error());
            case Engine.TurnOutcome.Terminated terminated ->
                    throw new java.util.concurrent.CancellationException("turn terminated");
            case Engine.TurnOutcome.Cancelled cancelled ->
                    throw new java.util.concurrent.CancellationException("turn cancelled");
        };
    }
}
