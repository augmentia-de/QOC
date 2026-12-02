package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;

import java.util.Set;

/**
 * Dispatches a workflow node to its execution logic.
 * Used as the subagentTool handler in QocEngine's workflow mode.
 */
public interface NodeDispatcher {

    NodeResult dispatch(WorkflowDefinition.Node node, WorkflowDefinition def,
                        WorkflowContext ctx, String input);

    /**
     * Registers an additional node handler.
     *
     * <p>This is the registration hook used by
     * {@link de.augmentia.qoc.workflowrunner.registry.NodeContributor}
     * implementations. A later registration for the same type replaces the
     * previous handler.</p>
     *
     * <p>The default implementation rejects registration so lightweight test
     * doubles and host adapters can implement only {@link #dispatch}.</p>
     *
     * @param type    node type or registry alias
     * @param handler handler to execute for that type
     */
    default void registerHandler(String type, NodeHandler handler) {
        throw new UnsupportedOperationException(
                "This NodeDispatcher does not support node handler registration");
    }

    /**
     * The node types currently backed by a handler. Lightweight dispatchers
     * may report an empty set; the production dispatcher exposes its registry
     * for coverage checks and diagnostics.
     */
    default Set<String> registeredNodeTypes() {
        return Set.of();
    }
}
