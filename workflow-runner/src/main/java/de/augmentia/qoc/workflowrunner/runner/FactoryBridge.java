package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;

/**
 * Bridge interface for factory-specific node dispatch.
 *
 * <p>Implemented by {@code workflow-runner-factory} and discovered via
 * {@link java.util.ServiceLoader}. When not on the classpath, factory nodes
 * are not available.</p>
 */
public interface FactoryBridge {

    /**
     * Whether this bridge can handle the given node type.
     */
    boolean canHandle(String nodeType);

    /**
     * Dispatch a factory node.
     *
     * @return the node result, or null if not handled
     */
    NodeResult dispatch(String nodeType, WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input);
}