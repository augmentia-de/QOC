package de.augmentia.qoc.runtime.spring.feature;

import de.augmentia.oc.engine.core.eval.PermissionDecision;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.ai.agent.Feature;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.ai.agent.RunException;
import org.springframework.ai.agent.tools.ToolCallInterceptor;

/**
 * Enforces the QOC permission decision before a tool executes:
 * {@code DENY} fails the run, {@code ASK} interrupts it for a human decision,
 * {@code ALLOW} proceeds.
 *
 * <p>The rule inputs (agent, session rules, approvals, policies) stay in the
 * QOC host; this feature only enforces the decision it is given.</p>
 */
public final class PermissionGateFeature implements Feature {

    /** Resolves the permission decision for one tool call. */
    @FunctionalInterface
    public interface PermissionResolver {
        PermissionDecision resolve(String toolName, String arguments, ExecutionContext context);
    }

    /** Payload of the interruption raised for an {@code ASK} decision. */
    public record ToolApprovalRequest(String toolName, String arguments, String message) {
        public ToolApprovalRequest {
            if (toolName == null) toolName = "";
            if (arguments == null) arguments = "";
            if (message == null) message = "";
        }
    }

    private final PermissionResolver resolver;

    public PermissionGateFeature(PermissionResolver resolver) {
        if (resolver == null) throw new IllegalArgumentException("resolver must not be null");
        this.resolver = resolver;
    }

    @Override
    public void install(ExecutionPipeline.Builder pipeline) {
        pipeline.installInterceptor((ToolCallInterceptor) this::aroundToolCall);
    }

    private String aroundToolCall(ToolCallInterceptor.Joinpoint jp, String name, String arguments,
            ExecutionContext context) {
        PermissionDecision decision = resolver.resolve(name, arguments, context);
        return switch (decision) {
            case PermissionDecision.Allowed allowed -> jp.proceed(name, arguments, context);
            case PermissionDecision.Ask ask -> throw new InteractionRequiredException(
                    new ToolApprovalRequest(name, arguments, ask.message().orElse("approval required")),
                    context.getRunId(), context.getPath());
            case PermissionDecision.Denied denied -> throw new RunException(context.getRunId(),
                    new IllegalStateException("permission denied: " + denied.reason()));
        };
    }
}
