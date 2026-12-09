package de.augmentia.qoc.workflowspring;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.ai.agent.RunException;
import org.springframework.ai.graph.Node;

/**
 * Adapts one QOC workflow node to a Spring AI Graph {@link Node}.
 *
 * <p>The node runs the QOC node execution (a {@link NodeExecutor}, typically
 * the {@code NodeDispatcher}) and maps the QOC {@link NodeResult} onto the
 * graph:</p>
 * <ul>
 *   <li>{@code COMPLETED} returns the node text,</li>
 *   <li>{@code PAUSED} throws an {@link InteractionRequiredException} carrying
 *       the approval identity,</li>
 *   <li>{@code FAILED} throws a {@link RunException}.</li>
 * </ul>
 *
 * <p>Structured output is written to the shared {@link WorkflowContext}, so
 * edge conditions and later nodes see exactly what the QOC executor would
 * have produced.</p>
 */
public final class NodeHandlerNodeAdapter {

    /** Executes one QOC node. */
    @FunctionalInterface
    public interface NodeExecutor {
        NodeResult execute(WorkflowDefinition.Node node, WorkflowDefinition definition,
                WorkflowContext context, String input);
    }

    /** Payload of the interruption raised when a node pauses. */
    public record PausedNode(String nodeId, String approvalId, String approvalUrl) {
        public PausedNode {
            if (nodeId == null) nodeId = "";
            if (approvalId == null) approvalId = "";
            if (approvalUrl == null) approvalUrl = "";
        }
    }

    private final WorkflowDefinition.Node node;
    private final WorkflowDefinition definition;
    private final WorkflowContext workflowContext;
    private final NodeExecutor executor;

    public NodeHandlerNodeAdapter(WorkflowDefinition.Node node, WorkflowDefinition definition,
            WorkflowContext workflowContext, NodeExecutor executor) {
        if (node == null) throw new IllegalArgumentException("node must not be null");
        if (definition == null) throw new IllegalArgumentException("definition must not be null");
        if (workflowContext == null) throw new IllegalArgumentException("workflowContext must not be null");
        if (executor == null) throw new IllegalArgumentException("executor must not be null");
        this.node = node;
        this.definition = definition;
        this.workflowContext = workflowContext;
        this.executor = executor;
    }

    /** The Spring graph node with the QOC node id as its name. */
    public Node<String, String> asNode() {
        return Node.builder(node.id())
                .inputType(String.class)
                .outputType(String.class)
                .action(ExecutionContext.class, (input, context) -> execute(input, context))
                .build();
    }

    private String execute(String input, ExecutionContext context) {
        NodeResult result = executor.execute(node, definition, workflowContext, input);
        workflowContext.setNodeOutput(node.id(), result.structured());
        return switch (result.status()) {
            case COMPLETED -> result.text();
            case PAUSED -> throw new InteractionRequiredException(
                    new PausedNode(node.id(), result.approvalId(), result.approvalUrl()),
                    context.getRunId(), context.getPath() + "/" + node.id());
            case FAILED -> throw new RunException(context.getRunId(), new IllegalStateException(
                    "node " + node.id() + " failed: "
                            + (result.errorCode() == null ? "" : result.errorCode() + " ") + result.text()));
        };
    }
}
