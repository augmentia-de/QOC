package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;

/**
 * Executes a single workflow node type.
 *
 * <p>Handlers are registered by {@link de.augmentia.qoc.workflowrunner.registry.NodeContributor}
 * implementations. The built-in node types are registered by
 * {@link BuiltInNodeContributor}; addons may register additional types or
 * override an existing one.</p>
 */
@FunctionalInterface
public interface NodeHandler {

    /**
     * @param node  the node to execute
     * @param def   the workflow definition the node belongs to
     * @param ctx   the mutable workflow context
     * @param input the input produced by the previous node
     * @return the node result
     */
    NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                      WorkflowContext ctx, String input);
}
