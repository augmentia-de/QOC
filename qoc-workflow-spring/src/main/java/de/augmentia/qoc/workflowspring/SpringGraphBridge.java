package de.augmentia.qoc.workflowspring;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.runner.ConditionEvaluator;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatcher;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.graph.GraphWalker;
import org.springframework.ai.graph.Graph;
import org.springframework.ai.graph.Node;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Compiles a QOC {@link WorkflowDefinition} into a Spring AI
 * {@link Graph} and walks it with the {@link GraphWalker}.
 *
 * <p>Node execution stays QOC: every graph node delegates to the
 * {@link NodeDispatcher} (via {@link NodeHandlerNodeAdapter}), so the ported
 * and not-yet-ported node types behave exactly as in the QOC executor. Edges
 * keep their QOC conditions and their declaration order; the condition
 * language is the QOC {@link ConditionEvaluator}.</p>
 *
 * <p>This is the Strangler Fig path of Phase 6: the graph runtime is Spring,
 * the node catalog is unchanged.</p>
 */
public final class SpringGraphBridge {

    private final WorkflowDefinition definition;
    private final NodeDispatcher dispatcher;
    private final WorkflowContext workflowContext;

    public SpringGraphBridge(WorkflowDefinition definition, NodeDispatcher dispatcher,
            WorkflowContext workflowContext) {
        if (definition == null) throw new IllegalArgumentException("definition must not be null");
        if (dispatcher == null) throw new IllegalArgumentException("dispatcher must not be null");
        if (workflowContext == null) throw new IllegalArgumentException("workflowContext must not be null");
        this.definition = definition;
        this.dispatcher = dispatcher;
        this.workflowContext = workflowContext;
    }

    /** The node that runs first: an explicit {@code start} node, else the first without incoming edges. */
    public String entryNodeId() {
        Set<String> targets = new HashSet<>();
        for (WorkflowDefinition.Edge edge : definition.edges()) {
            targets.add(edge.target());
        }
        for (WorkflowDefinition.Node node : definition.nodes()) {
            if ("start".equalsIgnoreCase(node.type()) || "entry".equalsIgnoreCase(node.type())) {
                return node.id();
            }
        }
        for (WorkflowDefinition.Node node : definition.nodes()) {
            if (!targets.contains(node.id())) {
                return node.id();
            }
        }
        if (definition.nodes().isEmpty()) {
            throw new IllegalStateException("workflow " + definition.id() + " has no nodes");
        }
        return definition.nodes().getFirst().id();
    }

    /** The graph, with the QOC entry node first and every terminal node wired to the end. */
    public Graph<String, String> compile() {
        String entry = entryNodeId();
        Map<String, Node<String, String>> nodes = new LinkedHashMap<>();
        for (WorkflowDefinition.Node node : definition.nodes()) {
            nodes.put(node.id(), new NodeHandlerNodeAdapter(node, definition, workflowContext,
                    dispatcher::dispatch).asNode());
        }
        Set<String> sources = new HashSet<>();
        for (WorkflowDefinition.Edge edge : definition.edges()) {
            sources.add(edge.source());
        }
        return Graph.builder().inputType(String.class).outputType(String.class).build(builder -> {
            builder.edge(builder.start, nodes.get(entry));
            for (WorkflowDefinition.Edge edge : definition.edges()) {
                Node<String, String> from = nodes.get(edge.source());
                Node<String, String> to = nodes.get(edge.target());
                if (from == null || to == null) continue;
                if (edge.condition().isBlank()) {
                    builder.edge(from, to);
                } else {
                    builder.conditionalEdge(from, to,
                            output -> ConditionEvaluator.matches(edge.condition(), workflowContext));
                }
            }
            for (WorkflowDefinition.Node node : definition.nodes()) {
                if (!sources.contains(node.id())) {
                    builder.edge(nodes.get(node.id()), builder.end);
                }
            }
        });
    }

    /** Compiles and walks the graph, returning the last node output. */
    public String run(String input, ExecutionContext context) {
        return new GraphWalker<>(compile()).walk(input == null ? "" : input, context);
    }
}
