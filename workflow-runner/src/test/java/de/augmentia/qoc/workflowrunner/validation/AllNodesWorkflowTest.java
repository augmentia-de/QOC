package de.augmentia.qoc.workflowrunner.validation;

import de.augmentia.qoc.workflowrunner.config.FactoryData;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistryLoader;
import de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalog;
import de.augmentia.qoc.workflowrunner.runner.BuiltInNodeContributor;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatcher;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;
import de.augmentia.qoc.workflowrunner.runner.WorkflowEventSink;
import de.augmentia.qoc.workflowrunner.runner.WorkflowStepProviderImpl;
import de.augmentia.qoc.workflowrunner.store.WorkflowJson;
import de.augmentia.oc.engine.runtime.step.StepResult;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The all-nodes smoke workflow must stay a complete, traversable coverage map
 * for the current node registry. The fake dispatcher executes the graph
 * without touching LLMs, external services or the file system; it proves that
 * every declared node is reachable and actually dispatched by the step
 * provider.
 */
class AllNodesWorkflowTest {

    private static final String[] CONFIG_DIRS = {
            "../../qoc-config",
            "qoc-config",
            "/data/qoc-config"
    };

    private static Path findConfigDir() {
        for (String path : CONFIG_DIRS) {
            Path dir = Path.of(path);
            if (Files.isDirectory(dir.resolve("workflows"))) return dir;
        }
        return null;
    }

    @Test
    void workflowCoversAndTraversesEveryRegisteredNode() throws Exception {
        Path cfg = findConfigDir();
        assumeTrue(cfg != null, "qoc-config not found");
        Path workflowFile = cfg.resolve("workflows/wf_all_tools.json");
        assumeTrue(Files.isRegularFile(workflowFile), "all-nodes workflow not found");

        NodeRegistry registry = NodeRegistryLoader.load(FactoryData.of(cfg));
        NodeTypeCatalog catalog = new NodeTypeCatalog(registry);
        try {
            WorkflowDefinition def = WorkflowJson.read(Files.readString(workflowFile));
            Set<String> knownAgents = loadAgentIds(cfg);
            GraphCompiler.ValidationResult validation = GraphCompiler.validate(def, knownAgents, catalog);
            assertTrue(validation.valid(), () -> String.join("\n", validation.errors()));

            Set<String> expected = new LinkedHashSet<>(registry.ids());
            expected.addAll(new BuiltInNodeContributor().contributedNodeIds());

            Set<String> declared = new LinkedHashSet<>();
            for (WorkflowDefinition.Node node : def.nodes()) {
                declared.add(GraphCompiler.resolveNodeType(node.type(), catalog));
            }

            List<String> missingFromGraph = new ArrayList<>();
            for (String type : expected) if (!declared.contains(type)) missingFromGraph.add(type);
            assertTrue(missingFromGraph.isEmpty(),
                    "all-nodes workflow is missing node types: " + missingFromGraph);

            List<String> unknownInGraph = new ArrayList<>();
            for (String type : declared) if (!expected.contains(type)) unknownInGraph.add(type);
            assertTrue(unknownInGraph.isEmpty(),
                    "all-nodes workflow declares unknown node types: " + unknownInGraph);

            Set<String> visited = executeWithFakeDispatcher(def, catalog);
            List<String> notVisited = new ArrayList<>();
            for (String type : expected) if (!visited.contains(type)) notVisited.add(type);
            assertTrue(notVisited.isEmpty(), "nodes never dispatched: " + notVisited);
        } finally {
            // no global state to restore
        }
    }

    private static Set<String> loadAgentIds(Path cfg) throws Exception {
        Set<String> ids = new HashSet<>();
        Path agents = cfg.resolve("agents");
        if (!Files.isDirectory(agents)) return ids;
        try (Stream<Path> files = Files.list(agents)) {
            files.filter(p -> p.getFileName().toString().endsWith(".json"))
                    .forEach(p -> ids.add(p.getFileName().toString()
                            .replaceFirst("\\.json$", "")));
        }
        return ids;
    }

    private static Set<String> executeWithFakeDispatcher(WorkflowDefinition def, NodeTypeCatalog catalog) {
        Set<String> visited = new LinkedHashSet<>();
        Map<String, Integer> loopVisits = new java.util.HashMap<>();
        NodeDispatcher fake = (node, d, ctx, input) -> {
            visited.add(GraphCompiler.resolveNodeType(node.type(), catalog));
            if ("guard".equals(node.type())) {
                ctx.setState("all_tools", true);
            }
            if ("loop".equals(node.type())) {
                String start = d.edges().stream()
                        .filter(e -> e.source().equals(node.id()))
                        .filter(e -> "start".equalsIgnoreCase(e.sourceHandle()))
                        .map(WorkflowDefinition.Edge::target)
                        .findFirst()
                        .orElse("DONE");
                String exit = d.edges().stream()
                        .filter(e -> e.source().equals(node.id()))
                        .filter(e -> e.sourceHandle() == null
                                || e.sourceHandle().isBlank()
                                || "out".equalsIgnoreCase(e.sourceHandle()))
                        .map(WorkflowDefinition.Edge::target)
                        .findFirst()
                        .orElse("DONE");
                int visit = loopVisits.merge(node.id(), 1, Integer::sum);
                ctx.setState("nextNode", visit == 1 ? start : exit);
            }
            return new NodeResult("ok", Map.of("status", "OK"));
        };
        WorkflowStepProviderImpl provider = new WorkflowStepProviderImpl(
                def, fake, WorkflowEventSink.none());
        WorkflowContext ctx = new WorkflowContext();

        for (int step = 1; step <= 200; step++) {
            StepResult result = provider.provideStep(step, ctx);
            if (result instanceof StepResult.WorkflowDone) return visited;
            if (result instanceof StepResult.Failed failed) {
                throw new AssertionError("fake traversal failed at step " + step + ": "
                        + failed.message());
            }
        }
        throw new AssertionError("workflow did not finish within 200 steps");
    }
}
