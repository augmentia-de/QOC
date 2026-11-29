package de.augmentia.qoc.workflowrunner.validation;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.store.WorkflowJson;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Structural and logical invariants for every workflow shipped in
 * {@code qoc-config/workflows}.
 *
 * <p>These checks guard the routing semantics of
 * {@code WorkflowStepProviderImpl#getNextNodeId}:</p>
 * <ul>
 *   <li>the graph must be connected from {@code start} and every node must be
 *       able to reach an {@code end} node;</li>
 *   <li>no non-{@code end} node may be a dead end;</li>
 *   <li>a {@code decision} branch must have a matching outgoing edge, otherwise
 *       the branch is dead and routing silently falls through;</li>
 *   <li>when no edge condition matches, routing falls back to the <em>first</em>
 *       outgoing edge, so an unconditional default must not be preceded by a
 *       conditional edge;</li>
 *   <li>multiple unconditional outgoing edges are ambiguous;</li>
 *   <li>a {@code loop} node needs {@code maxIterations} and a {@code start} plus
 *       an {@code out}/blank edge;</li>
 *   <li>{@code agentRef} and {@code workflowRef} must resolve.</li>
 * </ul>
 *
 * <p>Self-routing nodes ({@code loop}) are exempt from the fallback checks
 * because they set {@code nextNode} explicitly.</p>
 */
class AllWorkflowsStructuralValidationTest {

    private static final String[] WORKFLOW_DIRS = {
            "../../qoc-config/workflows",
            "qoc-config/workflows",
            "/data/qoc-config/workflows"
    };

    private static final String[] CONFIG_DIRS = {
            "../../qoc-config",
            "qoc-config",
            "/data/qoc-config"
    };

    private static Path findWorkflowDir() {
        for (String p : WORKFLOW_DIRS) {
            Path dir = Path.of(p);
            if (Files.isDirectory(dir)) return dir;
        }
        return null;
    }

    private static Path findConfigDir() {
        for (String p : CONFIG_DIRS) {
            Path dir = Path.of(p);
            if (Files.isDirectory(dir.resolve("workflows"))) return dir;
        }
        return null;
    }

    @Test
    void allWorkflowsRespectStructuralInvariants() throws Exception {
        Path dir = findWorkflowDir();
        assumeTrue(dir != null, "qoc-config/workflows not found");

        Path cfg = findConfigDir();
        Set<String> knownWorkflowIds = new HashSet<>();
        Map<Path, WorkflowDefinition> defs = new HashMap<>();

        List<Path> files;
        try (Stream<Path> s = Files.list(dir)) {
            files = s.filter(p -> p.getFileName().toString().endsWith(".json")).sorted().collect(Collectors.toList());
        }
        if (cfg != null) {
            Path rootGreenfield = cfg.resolve("wf_greenfield_01_14.json");
            if (Files.isRegularFile(rootGreenfield)) files.add(rootGreenfield);
        }
        List<String> violations = new ArrayList<>();
        for (Path f : files) {
            WorkflowDefinition def;
            try {
                def = WorkflowJson.read(Files.readString(f));
            } catch (RuntimeException ex) {
                Throwable cause = ex;
                StringBuilder chain = new StringBuilder();
                while (cause != null) { chain.append(" | ").append(cause.getClass().getSimpleName()).append(": ").append(cause.getMessage()); cause = cause.getCause(); }
                violations.add(f.getFileName() + ": cannot deserialize workflow:" + chain);
                continue;
            }
            defs.put(f, def);
            knownWorkflowIds.add(def.id());
        }

        Set<String> agentIds = new HashSet<>();
        if (cfg != null) {
            Path agentsDir = cfg.resolve("agents");
            if (Files.isDirectory(agentsDir)) {
                try (Stream<Path> s = Files.list(agentsDir)) {
                    s.filter(p -> p.getFileName().toString().endsWith(".json"))
                            .forEach(p -> {
                                String name = p.getFileName().toString();
                                agentIds.add(name.substring(0, name.length() - ".json".length()));
                            });
                }
            }
        }

        for (Map.Entry<Path, WorkflowDefinition> entry : defs.entrySet()) {
            String file = entry.getKey().getFileName().toString();
            check(file, entry.getValue(), knownWorkflowIds, agentIds, violations);
        }

        assertTrue(violations.isEmpty(),
                "Workflow structural violations:\n  - " + String.join("\n  - ", violations));
    }

    private void check(String file, WorkflowDefinition def,
                       Set<String> knownWorkflowIds, Set<String> agentIds,
                       List<String> violations) {
        Map<String, WorkflowDefinition.Node> nodes = new HashMap<>();
        for (WorkflowDefinition.Node n : def.nodes()) nodes.put(n.id(), n);
        List<WorkflowDefinition.Edge> edges = def.edges();

        String prefix = file + ": ";

        // 1) Edge endpoints exist.
        for (WorkflowDefinition.Edge e : edges) {
            if (!nodes.containsKey(e.source())) violations.add(prefix + "edge source '" + e.source() + "' is not a node");
            if (!nodes.containsKey(e.target())) violations.add(prefix + "edge target '" + e.target() + "' is not a node");
        }

        // 2) Exactly one start, at least one end.
        List<String> starts = nodes.values().stream().filter(n -> "start".equals(n.type())).map(WorkflowDefinition.Node::id).toList();
        Set<String> ends = nodes.values().stream().filter(n -> "end".equals(n.type())).map(WorkflowDefinition.Node::id).collect(Collectors.toSet());
        if (starts.size() != 1) violations.add(prefix + "expected exactly one start node, found " + starts.size());
        if (ends.isEmpty()) violations.add(prefix + "no end node");

        Map<String, List<WorkflowDefinition.Edge>> out = new HashMap<>();
        for (WorkflowDefinition.Edge e : edges) out.computeIfAbsent(e.source(), k -> new ArrayList<>()).add(e);

        // 3) Reachability from start (conditions ignored).
        if (starts.size() == 1) {
            Set<String> reachable = new HashSet<>();
            Deque<String> q = new ArrayDeque<>();
            reachable.add(starts.get(0));
            q.add(starts.get(0));
            while (!q.isEmpty()) {
                String cur = q.poll();
                for (WorkflowDefinition.Edge e : out.getOrDefault(cur, List.of())) {
                    if (nodes.containsKey(e.target()) && reachable.add(e.target())) q.add(e.target());
                }
            }
            for (String id : nodes.keySet()) {
                if (!reachable.contains(id)) violations.add(prefix + "node '" + id + "' is unreachable from start");
            }
        }

        // 4) Every node can reach an end (reverse BFS).
        Set<String> canReachEnd = new HashSet<>(ends);
        Deque<String> rq = new ArrayDeque<>(ends);
        while (!rq.isEmpty()) {
            String cur = rq.poll();
            for (WorkflowDefinition.Edge e : edges) {
                if (e.target().equals(cur) && nodes.containsKey(e.source()) && canReachEnd.add(e.source())) {
                    rq.add(e.source());
                }
            }
        }
        for (String id : nodes.keySet()) {
            if (!canReachEnd.contains(id)) violations.add(prefix + "node '" + id + "' cannot reach any end node");
        }

        // 5) No dead ends except end nodes.
        for (WorkflowDefinition.Node n : nodes.values()) {
            if (!"end".equals(n.type()) && out.getOrDefault(n.id(), List.of()).isEmpty()) {
                violations.add(prefix + "node '" + n.id() + "' (" + n.type() + ") is a dead end (no outgoing edge)");
            }
        }

        // 6) Decisions: every branch needs a real edge; loop constraints.
        for (WorkflowDefinition.Node n : nodes.values()) {
            if ("decision".equals(n.type())) {
                for (WorkflowDefinition.Branch b : n.data().branches()) {
                    if (b.target().isBlank()) continue;
                    boolean hasEdge = out.getOrDefault(n.id(), List.of()).stream().anyMatch(e -> e.target().equals(b.target()));
                    if (!hasEdge) {
                        violations.add(prefix + "decision '" + n.id() + "' branch '" + b.branchId()
                                + "' -> '" + b.target() + "' has no matching edge");
                    }
                }
            }
            if ("loop".equals(n.type())) {
                if (n.data().maxIterations() <= 0) {
                    violations.add(prefix + "loop '" + n.id() + "' has no maxIterations");
                }
                Set<String> handles = out.getOrDefault(n.id(), List.of()).stream()
                        .map(WorkflowDefinition.Edge::sourceHandle).collect(Collectors.toSet());
                if (!handles.contains("start")) violations.add(prefix + "loop '" + n.id() + "' has no 'start' edge");
                if (!(handles.contains("out") || handles.contains(""))) {
                    violations.add(prefix + "loop '" + n.id() + "' has no 'out'/blank exit edge");
                }
            }
        }

        // 7) Routing fallback / ambiguity.
        for (Map.Entry<String, List<WorkflowDefinition.Edge>> oe : out.entrySet()) {
            String src = oe.getKey();
            List<WorkflowDefinition.Edge> es = oe.getValue();
            WorkflowDefinition.Node node = nodes.get(src);
            String type = node == null ? "" : node.type();
            if (es.size() > 1 && !"loop".equals(type)) {
                List<WorkflowDefinition.Edge> uncond = es.stream().filter(e -> e.condition().isBlank()).toList();
                if (uncond.size() > 1) {
                    violations.add(prefix + "node '" + src + "' (" + type + ") has " + uncond.size()
                            + " unconditional outgoing edges (ambiguous routing)");
                }
                if (!es.get(0).condition().isBlank() && !uncond.isEmpty()) {
                    violations.add(prefix + "node '" + src + "' (" + type + ") first edge is conditional but a later "
                            + "unconditional default exists (fallback routes to the first edge)");
                }
            }
        }

        // 8) References resolve.
        for (WorkflowDefinition.Node n : nodes.values()) {
            String agentRef = n.data().agentRef();
            if (agentRef != null && !agentRef.isBlank()) {
                boolean inAgents = def.agents().stream().anyMatch(a -> agentRef.equals(a.id()));
                if (!inAgents && !agentIds.contains(agentRef)) {
                    violations.add(prefix + "node '" + n.id() + "' agentRef '" + agentRef + "' is not resolvable");
                }
            }
            String wfRef = n.data().workflowRef();
            if (wfRef != null && !wfRef.isBlank() && !knownWorkflowIds.contains(wfRef)) {
                violations.add(prefix + "node '" + n.id() + "' workflowRef '" + wfRef + "' does not resolve");
            }
        }
    }
}
