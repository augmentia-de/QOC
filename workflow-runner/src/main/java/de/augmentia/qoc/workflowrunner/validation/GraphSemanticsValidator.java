package de.augmentia.qoc.workflowrunner.validation;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Graph-level semantic checks (L1-L6) that {@link GraphCompiler} does not
 * perform on its own. See {@code .ai/memory/LESSONS_LEARNED.md}
 * („Logische Graph-Prüfung: 5 Prüfklassen").
 *
 * <p>These checks are <em>structural</em>: they do not require a running
 * engine. L1-L3 and L5 are hard errors for a runnable workflow; L4/L6 are
 * warnings unless the node contract declares an output schema.</p>
 */
public final class GraphSemanticsValidator {

    private GraphSemanticsValidator() {}

    /**
     * Runs all semantic checks and returns a list of human-readable findings.
     * Findings prefixed with {@code "WARN:"} are non-blocking.
     */
    public static List<String> validate(WorkflowDefinition def, NodeRegistry registry) {
        List<String> findings = new ArrayList<>();
        if (def == null || def.nodes() == null || def.nodes().isEmpty()) return findings;

        Map<String, WorkflowDefinition.Node> nodes = new LinkedHashMap<>();
        for (WorkflowDefinition.Node n : def.nodes()) nodes.put(n.id(), n);
        List<WorkflowDefinition.Edge> edges = def.edges() == null ? List.of() : def.edges();

        Map<String, List<WorkflowDefinition.Edge>> out = new HashMap<>();
        for (WorkflowDefinition.Edge e : edges) out.computeIfAbsent(e.source(), k -> new ArrayList<>()).add(e);

        // L1: reachability from start.
        List<String> starts = nodes.values().stream()
                .filter(n -> "start".equals(n.type())).map(WorkflowDefinition.Node::id).toList();
        if (starts.size() == 1) {
            Set<String> reachable = new HashSet<>();
            Deque<String> q = new ArrayDeque<>();
            reachable.add(starts.get(0)); q.add(starts.get(0));
            while (!q.isEmpty()) {
                String cur = q.poll();
                for (WorkflowDefinition.Edge e : out.getOrDefault(cur, List.of())) {
                    if (nodes.containsKey(e.target()) && reachable.add(e.target())) q.add(e.target());
                }
            }
            for (String id : nodes.keySet()) {
                if (!reachable.contains(id)) findings.add("Unreachable node '" + id + "'");
            }
        }

        // L2: every node can reach an end.
        Set<String> ends = nodes.values().stream()
                .filter(n -> "end".equals(n.type())).map(WorkflowDefinition.Node::id).collect(Collectors.toSet());
        Set<String> canReachEnd = new HashSet<>(ends);
        Deque<String> rq = new ArrayDeque<>(ends);
        while (!rq.isEmpty()) {
            String cur = rq.poll();
            for (WorkflowDefinition.Edge e : edges) {
                if (e.target().equals(cur) && nodes.containsKey(e.source())
                        && canReachEnd.add(e.source())) rq.add(e.source());
            }
        }
        for (String id : nodes.keySet()) {
            if (!canReachEnd.contains(id)) findings.add("Node '" + id + "' cannot reach any end node");
        }

        // L3: dead ends (non-end without outgoing edge).
        for (WorkflowDefinition.Node n : nodes.values()) {
            if (!"end".equals(n.type()) && out.getOrDefault(n.id(), List.of()).isEmpty()) {
                findings.add("Dead-end node '" + n.id() + "' (" + n.type() + ") has no outgoing edge");
            }
        }

        // L4: ambiguous fallback — more than one unconditional outgoing edge.
        // The step provider explicitly prefers the first unconditional edge as
        // the default when no condition matches, so a conditional edge before
        // that default is legal and not a hazard.
        for (Map.Entry<String, List<WorkflowDefinition.Edge>> oe : out.entrySet()) {
            String src = oe.getKey();
            List<WorkflowDefinition.Edge> es = oe.getValue();
            WorkflowDefinition.Node node = nodes.get(src);
            String type = node == null ? "" : node.type();
            if (es.size() > 1 && !"loop".equals(type)) {
                List<WorkflowDefinition.Edge> uncond = es.stream()
                        .filter(e -> e.condition() == null || e.condition().isBlank()).toList();
                if (uncond.size() > 1) {
                    findings.add("Node '" + src + "' has " + uncond.size()
                            + " unconditional outgoing edges (ambiguous routing)");
                }
                if (uncond.isEmpty()) {
                    findings.add("Node '" + src + "' has only conditional outgoing edges "
                            + "but no explicit default edge");
                }
            }
        }

        // L5: single conditional edge (decoration, never evaluated).
        for (Map.Entry<String, List<WorkflowDefinition.Edge>> oe : out.entrySet()) {
            String src = oe.getKey();
            List<WorkflowDefinition.Edge> es = oe.getValue();
            if (es.size() == 1 && es.get(0).condition() != null && !es.get(0).condition().isBlank()) {
                findings.add("WARN: Node '" + src + "' has a single conditional outgoing edge "
                        + "(condition is never evaluated)");
            }
        }

        // L6: decision branches must have a matching edge.
        for (WorkflowDefinition.Node n : nodes.values()) {
            if (!"decision".equals(n.type())) continue;
            for (WorkflowDefinition.Branch b : n.data().branches()) {
                if (b.target().isBlank()) continue;
                boolean hasEdge = out.getOrDefault(n.id(), List.of()).stream()
                        .anyMatch(e -> e.target().equals(b.target()));
                if (!hasEdge) {
                    findings.add("Decision '" + n.id() + "' branch '" + b.branchId()
                            + "' -> '" + b.target() + "' has no matching edge");
                }
            }
        }

        // L7 (extension): loop constraints.
        for (WorkflowDefinition.Node n : nodes.values()) {
            if (!"loop".equals(n.type())) continue;
            if (n.data().maxIterations() <= 0) {
                findings.add("Loop '" + n.id() + "' has no maxIterations");
            }
            Set<String> handles = out.getOrDefault(n.id(), List.of()).stream()
                    .map(WorkflowDefinition.Edge::sourceHandle).collect(Collectors.toSet());
            if (!handles.contains("start")) {
                findings.add("Loop '" + n.id() + "' has no 'start' edge");
            }
            if (!(handles.contains("out") || handles.contains(""))) {
                findings.add("Loop '" + n.id() + "' has no 'out'/blank exit edge");
            }
        }

        // L4/L6 (Feld-Existenz): Check that fields referenced in decision branch
        // conditions and edge conditions exist in the upstream node's output.
        // Since outputSchema is rarely populated, this is a WARN-level check.
        for (WorkflowDefinition.Node n : nodes.values()) {
            if (!"decision".equals(n.type())) continue;
            // Check if upstream node has an outputSchema
            List<WorkflowDefinition.Edge> incoming = edges.stream()
                    .filter(e -> e.target().equals(n.id())).toList();
            for (WorkflowDefinition.Edge in : incoming) {
                WorkflowDefinition.Node src = nodes.get(in.source());
                if (src == null || src.data() == null) continue;
                Map<String, Object> schema = src.data().responseSchema();
                if (schema == null || schema.isEmpty()) {
                    // No outputSchema declared → warn that field existence cannot be verified
                    for (WorkflowDefinition.Branch b : n.data().branches()) {
                        if (b.condition() == null || b.condition().isBlank()) continue;
                        String cond = b.condition().trim();
                        String field = cond.split("[^a-zA-Z0-9_]")[0];
                        if (!field.isEmpty() && !field.matches("true|false|null|\\d+")) {
                            findings.add("WARN: Decision '" + n.id() + "' references field '" + field
                                    + "' but upstream node '" + src.id() + "' has no outputSchema declared");
                        }
                    }
                } else {
                    // outputSchema declared → strict check: field must exist in schema
                    @SuppressWarnings("unchecked")
                    Map<String, Object> props = (Map<String, Object>) schema.getOrDefault("properties", Map.of());
                    for (WorkflowDefinition.Branch b : n.data().branches()) {
                        if (b.condition() == null || b.condition().isBlank()) continue;
                        String cond = b.condition().trim();
                        String field = cond.split("[^a-zA-Z0-9_]")[0];
                        if (!field.isEmpty() && !field.matches("true|false|null|\\d+")) {
                            if (!props.containsKey(field)) {
                                findings.add("Decision '" + n.id() + "' references field '" + field
                                        + "' which is not declared in upstream node '" + src.id()
                                        + "' outputSchema");
                            }
                        }
                    }
                }
            }
        }

        return findings;
    }
}
