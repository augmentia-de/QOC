package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;

import java.util.Map;

/**
 * Test contributor that registers an {@code echo} node. It is discovered via
 * the test-classpath service file so the ServiceLoader path is exercised.
 */
public final class EchoNodeContributor implements NodeContributor {

    @Override
    public void register(NodeRegistry registry, NodeDispatcher dispatcher) {
        dispatcher.registerHandler("echo", (node, def, ctx, input) -> {
            String text = input == null ? "" : input;
            ctx.setNodeOutput(node.id(), text);
            return new NodeResult(text, Map.of("echo", text));
        });
    }
}
