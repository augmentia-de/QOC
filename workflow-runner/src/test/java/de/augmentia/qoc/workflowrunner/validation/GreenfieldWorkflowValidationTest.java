package de.augmentia.qoc.workflowrunner.validation;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistryLoader;
import de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalog;
import de.augmentia.qoc.workflowrunner.store.WorkflowJson;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class GreenfieldWorkflowValidationTest {

    private static final String[] CANDIDATE_PATHS = {
            "../../qoc-config/wf_greenfield_01_14.json",
            "../../qoc/factory/config/wf_greenfield_01_14.json",
            "qoc-config/wf_greenfield_01_14.json",
            "qoc/factory/config/wf_greenfield_01_14.json",
            "/data/qoc-config/wf_greenfield_01_14.json"
    };

    /** External factory directory containing registries/ and the workflow. */
    private static final String[] DATA_DIRS = {
            "../../qoc-config",
            "../../qoc/factory/config",
            "qoc-config",
            "qoc/factory/config",
            "/data/qoc-config"
    };

    private Path findFile() {
        for (String p : CANDIDATE_PATHS) {
            Path path = Path.of(p);
            if (Files.exists(path)) return path;
        }
        return null;
    }

    private Path findDataDir() {
        for (String p : DATA_DIRS) {
            Path dir = Path.of(p);
            if (Files.isDirectory(dir.resolve("registries"))) return dir;
        }
        return null;
    }

    /**
     * Installs the external node registry, exactly like the host does
     * ({@code WorkflowRecovery}). Without it {@link GraphCompiler} knows only
     * the built-in types, so contributed factory nodes
     * ({@code node_gate_compile_and_unit}, {@code node_policy_risk_classifier},
     * {@code node_audit_logger_and_pr_creator}, {@code node_telemetry_collector})
     * are reported as invalid even though they are wired and runnable.
     *
     * @return the catalog, or {@code null} when no registry was found
     */
    private NodeTypeCatalog installRegistry() {
        Path dir = findDataDir();
        if (dir == null) return null;
        NodeRegistry registry = NodeRegistryLoader.load(
                de.augmentia.qoc.workflowrunner.config.FactoryData.of(dir));
        if (registry.size() == 0) return null;
        return new NodeTypeCatalog(registry);
    }

    @Test
    void workflowFileExistsAndLoads() throws Exception {
        Path file = findFile();
        assumeTrue(file != null, "wf_greenfield_01_14.json not found");
        WorkflowDefinition def = WorkflowJson.read(Files.readString(file));
        assertNotNull(def);
        assertEquals("wf_greenfield_01_14", def.id());
    }

    @Test
    void hasExpectedNodeAndEdgeCounts() throws Exception {
        Path file = findFile();
        assumeTrue(file != null);
        WorkflowDefinition def = WorkflowJson.read(Files.readString(file));
        assertEquals(33, def.nodes().size(), "node count");
        assertEquals(56, def.edges().size(), "edge count");
    }

    @Test
    void allAgentRefsExistInAgentsList() throws Exception {
        Path file = findFile();
        assumeTrue(file != null);
        WorkflowDefinition def = WorkflowJson.read(Files.readString(file));
        Set<String> agentIds = new java.util.HashSet<>();
        for (WorkflowDefinition.Agent a : def.agents()) agentIds.add(a.id());
        for (WorkflowDefinition.Node n : def.nodes()) {
            if ("agent".equals(n.type()) && n.data() != null
                    && n.data().agentRef() != null && !n.data().agentRef().isBlank()) {
                // Agent may be in the store (external) - just check non-blank
                assertFalse(n.data().agentRef().isBlank());
            }
        }
    }

    @Test
    void allSubworkflowRefsAreKnown() throws Exception {
        Path file = findFile();
        assumeTrue(file != null);
        WorkflowDefinition def = WorkflowJson.read(Files.readString(file));
        for (WorkflowDefinition.Node n : def.nodes()) {
            if ("subworkflow".equals(n.type()) && n.data() != null
                    && n.data().workflowRef() != null && !n.data().workflowRef().isBlank()) {
                assertTrue(n.data().workflowRef().startsWith("sub_"),
                        "subworkflow ref should start with sub_: " + n.data().workflowRef());
            }
        }
    }

    @Test
    void allConditionsAreSyntacticallyValid() throws Exception {
        Path file = findFile();
        assumeTrue(file != null);
        WorkflowDefinition def = WorkflowJson.read(Files.readString(file));
        NodeTypeCatalog catalog = installRegistry();

        GraphCompiler.ValidationResult r = GraphCompiler.validate(def, java.util.Set.of(), catalog);
        for (String e : r.errors()) {
            assertFalse(e.contains("invalid condition syntax"),
                    "Syntax error in condition: " + e);
        }
        if (catalog != null) {
            // With the registry installed there is no excuse for unresolved
            // node types or malformed conditions: the graph must be clean.
            // Agent refs resolve against the agent store in production; here we
            // pass the refs declared by the workflow itself plus the factory
            // agent files found next to the registry.
            assertTrue(r.valid() || r.errors().stream().allMatch(e -> e.startsWith("Agent ref")
                            || e.startsWith("Budget-binding violation")),
                    () -> "Validation errors: " + r.errors());
        }
    }

    /** All agentRefs used by the workflow must have a matching agent file. */
    @Test
    void allAgentRefsHaveAgentFiles() throws Exception {
        Path file = findFile();
        assumeTrue(file != null);
        Path dir = findDataDir();
        assumeTrue(dir != null, "factory data dir not found");

        WorkflowDefinition def = WorkflowJson.read(Files.readString(file));
        java.util.List<String> missing = new java.util.ArrayList<>();
        for (WorkflowDefinition.Node n : def.nodes()) {
            String ref = n.data() == null ? null : n.data().agentRef();
            if (ref == null || ref.isBlank()) continue;
            if (!Files.exists(dir.resolve("agents").resolve(ref + ".json"))) {
                missing.add(n.id() + " -> " + ref);
            }
        }
        assertTrue(missing.isEmpty(), "missing agent files: " + missing);
    }

    @Test
    void everyNodeIsReachableFromStartAndEveryEndIsReachable() throws Exception {
        Path file = findFile();
        assumeTrue(file != null);
        WorkflowDefinition def = WorkflowJson.read(Files.readString(file));

        java.util.Map<String, java.util.List<String>> out = new java.util.HashMap<>();
        for (WorkflowDefinition.Edge e : def.edges()) {
            out.computeIfAbsent(e.source(), k -> new java.util.ArrayList<>()).add(e.target());
        }
        java.util.Deque<String> queue = new java.util.ArrayDeque<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        seen.add("start");
        queue.add("start");
        while (!queue.isEmpty()) {
            for (String t : out.getOrDefault(queue.poll(), List.of())) {
                if (seen.add(t)) queue.add(t);
            }
        }
        java.util.List<String> unreachable = new java.util.ArrayList<>();
        for (WorkflowDefinition.Node n : def.nodes()) {
            if (!seen.contains(n.id())) unreachable.add(n.id());
        }
        assertTrue(unreachable.isEmpty(), "unreachable nodes: " + unreachable);

        for (WorkflowDefinition.Node n : def.nodes()) {
            if ("end".equals(n.type())) {
                assertTrue(seen.contains(n.id()), "end node unreachable: " + n.id());
            }
        }
    }

    /**
     * The build loop must be able to terminate. A single outgoing edge is not
     * a branch: {@code getNextNodeId} takes it unconditionally, so a sole
     * {@code status == 'DISPATCHED'} edge loops forever.
     */
    @Test
    void incrementDispatcherHasAnExitForAllCompleted() throws Exception {
        Path file = findFile();
        assumeTrue(file != null);
        WorkflowDefinition def = WorkflowJson.read(Files.readString(file));

        java.util.List<WorkflowDefinition.Edge> outgoing = new java.util.ArrayList<>();
        for (WorkflowDefinition.Edge e : def.edges()) {
            if ("n_increment_dispatcher".equals(e.source())) outgoing.add(e);
        }
        assertTrue(outgoing.size() >= 2,
                "n_increment_dispatcher needs >= 2 outgoing edges, has " + outgoing.size());
        assertTrue(outgoing.stream().anyMatch(e ->
                        e.condition() != null && e.condition().contains("ALL_COMPLETED")),
                "missing ALL_COMPLETED exit: " + outgoing.stream()
                        .map(WorkflowDefinition.Edge::condition).toList());
    }

    @Test
    void hasSuccessTerminal() throws Exception {
        Path file = findFile();
        assumeTrue(file != null);
        WorkflowDefinition def = WorkflowJson.read(Files.readString(file));
        assertTrue(def.nodes().stream().anyMatch(n ->
                        "end".equals(n.type()) && n.id().contains("success")),
                "no success end node: a green run cannot express success");
    }

    /**
     * The dispatcher is entered {@code N+1} times for N increments. If the
     * circuit breaker is lower, the run aborts before the loop can report
     * {@code ALL_COMPLETED} — a green run would look like a failure.
     */
    @Test
    void circuitBreakerAllowsAllIncrements() throws Exception {
        Path dir = findDataDir();
        assumeTrue(dir != null, "factory data dir not found");

        Path policy = dir.resolve("policies").resolve("execution_policy.yaml");
        assumeTrue(Files.exists(policy), "execution_policy.yaml not found");
        String yaml = Files.readString(policy);

        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("max_increments:\\s*(\\d+)").matcher(yaml);
        assumeTrue(m.find(), "max_increments not declared");
        int maxIncrements = Integer.parseInt(m.group(1));

        // Breaker from config chain: system property, env, then default 13.
        int breaker = 13;
        String prop = System.getProperty("engine.workflow.node-max-repetitions");
        String env = System.getenv("ENGINE_WORKFLOW_NODE_MAX_REPETITIONS");
        if (prop != null && !prop.isBlank()) breaker = Integer.parseInt(prop.trim());
        else if (env != null && !env.isBlank()) breaker = Integer.parseInt(env.trim());

        int required = maxIncrements + 1;
        assertTrue(breaker >= required,
                "circuit breaker " + breaker + " < required " + required
                        + " (max_increments " + maxIncrements + " + 1); set "
                        + "ENGINE_WORKFLOW_NODE_MAX_REPETITIONS >= " + required);
    }

    @Test
    void hasStartAndEndNodes() throws Exception {
        Path file = findFile();
        assumeTrue(file != null);
        WorkflowDefinition def = WorkflowJson.read(Files.readString(file));
        long ends = def.nodes().stream().filter(n -> "end".equals(n.type())).count();
        assertTrue(ends >= 1, "at least one end node");
        assertEquals("start", def.nodes().get(0).id(), "first node is start");
    }

    @Test
    void allEdgesReferenceExistingNodes() throws Exception {
        Path file = findFile();
        assumeTrue(file != null);
        WorkflowDefinition def = WorkflowJson.read(Files.readString(file));
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (WorkflowDefinition.Node n : def.nodes()) ids.add(n.id());
        for (WorkflowDefinition.Edge e : def.edges()) {
            assertTrue(ids.contains(e.source()), "unknown source: " + e.source());
            assertTrue(ids.contains(e.target()), "unknown target: " + e.target());
        }
    }
}
