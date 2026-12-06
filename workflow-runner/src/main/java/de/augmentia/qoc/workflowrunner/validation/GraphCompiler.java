package de.augmentia.qoc.workflowrunner.validation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.registry.NodeDescriptor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalog;
import de.augmentia.qoc.workflowrunner.runner.ContractViolationException;
import de.augmentia.qoc.workflowrunner.runner.NodeConfigMerger;
import de.augmentia.qoc.workflowrunner.runner.NodeContractValidator;
import de.augmentia.qoc.workflowrunner.runner.TemplateResolver;
import de.augmentia.qoc.workflowrunner.runner.TopologicalSort;

import java.util.*;

/**
 * Validates workflow definitions (node types, edges, agent refs, cycles).
 * Ported from agentflow's GraphCompiler (simplified).
 *
 * <p>Additional SDLC-workflow invariants (spec: docs/spec/agents/05-aisdlc-workflow.md):</p>
 * <ul>
 *   <li><b>Gate-bypass invariant (SDW-07):</b> Every path from start to end
 *       that skips a {@code hitl} gate node must traverse a decision branch
 *       whose condition references the conservative change classification
 *       (delta markers). Any other bypass is a validation error.</li>
 *   <li><b>Budget binding (SDW-03):</b> Every edge that lies on a cycle must
 *       be anchored at a counted node (a {@code loop} node or a {@code hitl}
 *       node with {@code maxIterations > 1}); unbounded revisit loops are a
 *       validation error.</li>
 * </ul>
 */
public class GraphCompiler {

    /**
     * Built-in node types. This set is the fallback: when a node registry is
     * configured (see {@code NodeRegistryLoader}) the registry is authoritative
     * and this set is not consulted.
     */
    private static final Set<String> BUILT_IN_NODE_TYPES = Set.of(
            "agent", "agent_followup", "start", "decision", "loop", "fork", "join", "hitl", "subworkflow", "end",
            "mcp_call", "rest_call", "context_agent_executor", "compact",
            "guard", "inject", "classify",
            "patch_applier", "test_integrity_snapshot", "deterministic_scaffolder",
            "node_patch_applier", "node_test_integrity_snapshot", "node_deterministic_scaffolder",
            "policy_intake_validator", "node_policy_intake_validator",
            "spec_completeness_and_slicer", "node_spec_completeness_and_slicer",
            "shared_asset_discovery", "node_shared_asset_discovery",
            "openrewrite_executor", "node_openrewrite_executor",
            "contract_validator", "node_contract_validator",
            "increment_dispatcher", "node_increment_dispatcher",
            "plan_validator", "node_plan_validator",
            "change_surface_validator", "node_change_surface_validator",
            "recovery_applier", "node_recovery_applier",
            "node_workflow_plan_build", "node_workflow_persist");

    /**
     * Registry supplied by the host. {@code null} means "not configured" and
     * keeps only the built-in node types valid.
     *
     * <p>A configured registry is <em>additive</em>: the built-in node types
     * stay valid so existing workflows keep working, and every canonical
     * registry ID plus its aliases becomes valid as well. That is what lets a
     * contributed factory node appear in a graph without weakening the
     * validation of the built-in kinds.</p>
     */
    private static volatile NodeRegistry nodeRegistry;
    /**
     * Configured catalog installed by the host. It is the authoritative source
     * for node descriptors and handler mappings; {@link #nodeRegistry} remains
     * as a compatibility bridge for callers that only know the raw registry.
     */
    private static volatile NodeTypeCatalog nodeTypeCatalog;

    private static final ObjectMapper SCHEMA_MAPPER = new ObjectMapper();

    /** Node types that require an agent (agentRef). */
    private static final Set<String> AGENT_NODE_TYPES =
            Set.of("agent", "context_agent_executor");

    /**
     * Condition markers that mark a decision branch as the legal delta
     * (gate-skipping) path. Conservative change classification only:
     * contract_impact, breaking, scope — see spec agents/05, SDW-07.
     */
    private static final Set<String> DELTA_CONDITION_MARKERS = Set.of(
            "state.contract_impact", "state.change.contract_impact",
            "state.breaking", "state.change.breaking",
            "state.scope", "state.change.scope");

    public record ValidationResult(boolean valid, List<String> errors, String summary) {}

    /**
     * Installs the node registry used for node-type validation.
     *
     * @param registry the registry, or {@code null} to fall back to the built-in
     *                 node types
     */
    public static void useNodeRegistry(NodeRegistry registry) {
        if (registry == null || registry.size() == 0) {
            nodeRegistry = null;
            nodeTypeCatalog = null;
            return;
        }
        nodeRegistry = registry;
        nodeTypeCatalog = new NodeTypeCatalog(registry);
    }

    /** Installs a per-host catalog snapshot. */
    public static void useNodeCatalog(NodeTypeCatalog catalog) {
        if (catalog == null || catalog.size() == 0) {
            nodeRegistry = null;
            nodeTypeCatalog = null;
            return;
        }
        nodeTypeCatalog = catalog;
        nodeRegistry = catalog.registry();
    }

    /**
     * Register a dynamically loaded node type. Kept for host compatibility;
     * dynamic JAR loading itself is not part of Weg A.
     */
    public static void registerDynamicNodeType(String id, String type, String displayName, String description) {
        NodeRegistry registry = nodeRegistry();
        if (registry != null) {
            registry.registerDynamic(id, type, displayName, description);
        }
    }

    /** The registry currently in effect, or {@code null} when none is configured. */
    public static NodeRegistry nodeRegistry() {
        NodeTypeCatalog catalog = nodeTypeCatalog;
        return catalog == null ? nodeRegistry : catalog.registry();
    }

    /** The catalog currently installed by the host, or {@code null}. */
    public static NodeTypeCatalog nodeTypeCatalog() {
        return nodeTypeCatalog;
    }

    /** Node types accepted by the compiler (built-ins plus registry IDs/aliases). */
    public static Set<String> validNodeTypes() {
        return validNodeTypes(nodeTypeCatalog());
    }

    /** Node types accepted with an explicit catalog. Built-ins stay valid. */
    public static Set<String> validNodeTypes(NodeTypeCatalog catalog) {
        if (catalog == null) return BUILT_IN_NODE_TYPES;
        Set<String> types = new LinkedHashSet<>(BUILT_IN_NODE_TYPES);
        types.addAll(catalog.ids());
        types.addAll(catalog.aliases());
        return Collections.unmodifiableSet(types);
    }

    /**
     * Resolves a node type to its canonical form. Without a registry the input
     * is returned unchanged.
     */
    public static String resolveNodeType(String type) {
        NodeTypeCatalog catalog = nodeTypeCatalog();
        return catalog == null || type == null ? type : catalog.resolve(type);
    }

    public static ValidationResult validateSemantics(WorkflowDefinition def) {
        return validateSemantics(def, nodeTypeCatalog());
    }

    public static ValidationResult validateSemantics(WorkflowDefinition def, NodeTypeCatalog catalog) {
        List<String> errors = new ArrayList<>();
        if (def == null) {
            return new ValidationResult(false, List.of("Definition is null"), null);
        }
        for (String finding : GraphSemanticsValidator.validate(def,
                catalog == null ? null : catalog.registry())) {
            if (!finding.startsWith("WARN:")) {
                errors.add(finding);
            }
        }
        String summary = errors.isEmpty()
                ? def.name() + " (" + def.nodes().size() + " nodes, semantics ok)"
                : null;
        return new ValidationResult(errors.isEmpty(), errors, summary);
    }


    /**
     * Validates a definition and additionally accepts agents that live outside
     * the definition (global agent store, Option B). {@code externalAgentIds}
     * may be empty for self-contained definitions.
     */
    public static ValidationResult validate(WorkflowDefinition def, Set<String> externalAgentIds) {
        return validate(def, externalAgentIds, true, nodeTypeCatalog());
    }

    /** Validation with an explicit catalog snapshot. */
    public static ValidationResult validate(WorkflowDefinition def, Set<String> externalAgentIds,
                                            NodeTypeCatalog catalog) {
        return validate(def, externalAgentIds, true, catalog);
    }

    /**
     * Validation used before executing a workflow.
     *
     * <p>Unlike {@link #validate(WorkflowDefinition, Set)}, this mode permits
     * revisit cycles without an explicit {@code loop}/{@code hitl} anchor. The
     * step provider always enforces {@code ENGINE_WORKFLOW_NODE_MAX_REPETITIONS}
     * at runtime, so such definitions are runnable without a static budget
     * node. Authoring and generation flows still use the strict overload.</p>
     */
    public static ValidationResult validateForExecution(WorkflowDefinition def,
                                                        Set<String> externalAgentIds) {
        return validate(def, externalAgentIds, false, nodeTypeCatalog());
    }

    /** Execution validation with an explicit catalog snapshot. */
    public static ValidationResult validateForExecution(WorkflowDefinition def,
                                                        Set<String> externalAgentIds,
                                                        NodeTypeCatalog catalog) {
        return validate(def, externalAgentIds, false, catalog);
    }

    /** Strict validation with no external agents. */
    public static ValidationResult validate(WorkflowDefinition def) {
        return validate(def, Set.of(), true, nodeTypeCatalog());
    }

    /** Execution validation with no external agents. */
    public static ValidationResult validateForExecution(WorkflowDefinition def) {
        return validate(def, Set.of(), false, nodeTypeCatalog());
    }

    private static ValidationResult validate(WorkflowDefinition def, Set<String> externalAgentIds,
                                             boolean enforceCycleBudgets, NodeTypeCatalog catalog) {
        List<String> errors = new ArrayList<>();
        if (def == null) {
            return new ValidationResult(false, List.of("Definition is null"), null);
        }
        if (def.id() == null || def.id().isBlank()) {
            errors.add("Workflow ID is required");
        }
        if (def.nodes() == null || def.nodes().isEmpty()) {
            errors.add("Workflow must have at least one node");
        }

        Set<String> validTypes = validNodeTypes(catalog);

        // Check node types
        Map<String, WorkflowDefinition.Node> nodeById = new LinkedHashMap<>();
        for (WorkflowDefinition.Node n : def.nodes()) {
            if (n.id() == null || n.id().isBlank()) {
                errors.add("Node ID is required");
            }
            if (nodeById.containsKey(n.id())) {
                errors.add("Duplicate node ID: " + n.id());
            }
            nodeById.put(n.id(), n);
            if (!validTypes.contains(n.type())) {
                errors.add("Invalid node type '" + n.type() + "' for node " + n.id());
            } else {
                validateNodeArgs(n, catalog, errors);
            }
            // Agent nodes must have agentRef
            if (AGENT_NODE_TYPES.contains(n.type())) {
                if (n.data() == null || n.data().agentRef() == null || n.data().agentRef().isBlank()) {
                    errors.add("Agent node " + n.id() + " requires agentRef");
                }
            }
        }

        Set<String> nodeIds = new HashSet<>();
        for (WorkflowDefinition.Node n : def.nodes()) {
            if (n.id() != null && !n.id().isBlank()) nodeIds.add(n.id());
        }

        // Check edges
        List<WorkflowDefinition.Edge> edges = new ArrayList<>();
        Set<String> edgeIds = new HashSet<>();
        for (WorkflowDefinition.Edge e : def.edges()) {
            if (e.id() == null || e.id().isBlank()) {
                errors.add("Edge ID is required for edge '" + e.source() + "' -> '" + e.target() + "'");
            } else if (!edgeIds.add(e.id())) {
                errors.add("Duplicate edge ID: " + e.id());
            }
            if (!nodeById.containsKey(e.source())) {
                errors.add("Edge source '" + e.source() + "' not found");
            }
            if (!nodeById.containsKey(e.target())) {
                errors.add("Edge target '" + e.target() + "' not found");
            }
            checkCondition(e.source() + "->" + e.target(), "edge condition", e.condition(), nodeIds, errors);
            edges.add(e);
        }

        // Check agent refs
        Set<String> agentIds = new HashSet<>();
        for (WorkflowDefinition.Agent a : def.agents()) {
            agentIds.add(a.id());
        }
        if (externalAgentIds != null) agentIds.addAll(externalAgentIds);
        for (WorkflowDefinition.Node n : def.nodes()) {
            if (AGENT_NODE_TYPES.contains(n.type()) && n.data() != null
                    && n.data().agentRef() != null
                    && !n.data().agentRef().isBlank()) {
                if (!agentIds.contains(n.data().agentRef())) {
                    errors.add("Agent ref '" + n.data().agentRef() + "' not found in agents[]");
                }
            }
        }

        // Cycles: edge-based loops are allowed; execution is bounded by the
        // global step limit and the circuit breaker. In strict authoring mode,
        // revisit loops must additionally be budget-anchored (SDW-03).
        if (enforceCycleBudgets) {
            try {
                TopologicalSort.sort(def);
            } catch (IllegalStateException e) {
                List<String> unanchored = unanchoredCycles(nodeById, edges);
                if (!unanchored.isEmpty()) {
                    errors.add("Cycle detected in workflow graph (unanchored: "
                            + String.join(", ", unanchored) + ")");
                }
                // else: legal revisit loop - no error
            }
        }

        // Template validation: placeholders unknown to the resolver,
        // otherwise they end up unresolved in the LLM prompt.
        errors.addAll(validateTemplates(def, nodeIds));

        // A runnable graph needs exactly one deterministic entry point. Multiple
        // starts make the execution order dependent on list order; no start
        // silently falls back to an arbitrary source node.
        long startCount = def.nodes().stream().filter(n -> "start".equals(n.type())).count();
        if (startCount == 0) {
            errors.add("Workflow must have exactly one 'start' node (found 0)");
        } else if (startCount > 1) {
            errors.add("Workflow must have exactly one 'start' node (found " + startCount + ")");
        }
        long endCount = def.nodes().stream().filter(n -> "end".equals(n.type())).count();
        if (endCount == 0) {
            errors.add("Workflow must have at least one 'end' node");
        }

        // Check fork/join shape...
        // a join at least two incoming edges. Otherwise the node is decorative.
        for (WorkflowDefinition.Node n : def.nodes()) {
            if ("fork".equals(n.type())) {
                if (TopologicalSort.outgoingTargets(def, n.id()).size() < 2) {
                    errors.add("Fork node " + n.id() + " requires at least two outgoing edges");
                }
            } else if ("join".equals(n.type())) {
                if (TopologicalSort.incomingSources(def, n.id()).size() < 2) {
                    errors.add("Join node " + n.id() + " requires at least two incoming edges");
                }
            }
        }

        // SDW-07: gate-bypass invariant
        errors.addAll(validateGateBypass(nodeById, edges));
        // SDW-03: budget binding on cyclic (revisit) edges. Execution validation
        // relies on the runtime circuit breaker instead of a static anchor.
        if (enforceCycleBudgets) {
            errors.addAll(validateBudgetBinding(nodeById, edges));
        }

        String summary = errors.isEmpty()
                ? def.name() + " (" + def.nodes().size() + " nodes, " + def.agents().size() + " agents)"
                : null;

        return new ValidationResult(errors.isEmpty(), errors, summary);
    }

    /**
     * Template-only validation, usable while a definition is still a draft.
     *
     * <p>Deliberately weaker than {@link #validate}: it does not require an
     * {@code end} node, agent refs or a connected graph, so the editor can save
     * work in progress. Templates, however, are checked strictly — an
     * unresolvable placeholder is a defect at any stage and can never be fixed
     * by adding nodes later... except by creating the missing node, which is
     * exactly why unknown references are reported as errors only when node IDs
     * are compared.</p>
     */
    public static ValidationResult validateTemplatesOnly(WorkflowDefinition def) {
        if (def == null) {
            return new ValidationResult(false, List.of("Definition is null"), null);
        }
        Set<String> nodeIds = new HashSet<>();
        for (WorkflowDefinition.Node n : def.nodes()) {
            if (n.id() != null && !n.id().isBlank()) nodeIds.add(n.id());
        }
        List<String> errors = validateTemplates(def, nodeIds);
        String summary = errors.isEmpty()
                ? def.name() + " (" + def.nodes().size() + " nodes, templates ok)"
                : null;
        return new ValidationResult(errors.isEmpty(), errors, summary);
    }

    /**
     * Validates the effective node arguments against the descriptor input
     * schema. Values that contain a template placeholder are skipped because
     * they are only known at run time; all static values are checked.
     */
    private static void validateNodeArgs(WorkflowDefinition.Node node,
                                         NodeTypeCatalog catalog,
                                         List<String> errors) {
        if (catalog == null || node == null) return;
        NodeDescriptor descriptor = catalog.descriptor(node.type());
        if (descriptor == null || descriptor.inputSchema() == null
                || descriptor.inputSchema().isNull() || descriptor.inputSchema().isEmpty()) {
            return;
        }
        Map<String, Object> args = NodeConfigMerger.effectiveArgs(node, descriptor);
        if (containsTemplate(args)) return;
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> schema = SCHEMA_MAPPER.convertValue(
                    descriptor.inputSchema(), Map.class);
            NodeContractValidator.validate(schema, args);
        } catch (ContractViolationException e) {
            errors.add("Node " + node.id() + " (args): " + e.path() + " " + e.getMessage());
        } catch (RuntimeException e) {
            errors.add("Node " + node.id() + " has an invalid inputSchema: " + e.getMessage());
        }
    }

    private static boolean containsTemplate(Object value) {
        if (value instanceof String s) return s.contains("${");
        if (value instanceof Map<?, ?> map) {
            for (Object v : map.values()) if (containsTemplate(v)) return true;
            return false;
        }
        if (value instanceof Collection<?> collection) {
            for (Object v : collection) if (containsTemplate(v)) return true;
            return false;
        }
        return false;
    }

    /**
     * Validates every placeholder-bearing string field of every node.
     *
     * <p>Checked fields: {@code title} (prompt templates), {@code defaultTarget}
     * ({@code defaultTarget} input), {@code exitCondition} and branch conditions
     * (condition paths), plus string values in {@code args} (tool arguments).
     * Node IDs with hyphens are supported because that is what the editor
     * generates.</p>
     */
    private static List<String> validateTemplates(WorkflowDefinition def, Set<String> nodeIds) {
        List<String> errors = new ArrayList<>();
        for (WorkflowDefinition.Node n : def.nodes()) {
            WorkflowDefinition.NodeData d = n.data();
            if (d == null) continue;
            checkTemplate(n.id(), "title", d.title(), nodeIds, errors);
            checkTemplate(n.id(), "defaultTarget", d.defaultTarget(), nodeIds, errors);
            checkCondition(n.id(), "exitCondition", d.exitCondition(), nodeIds, errors);
            for (WorkflowDefinition.Branch b : d.branches()) {
                checkCondition(n.id(), "branch condition", b.condition(), nodeIds, errors);
            }
            for (Map.Entry<String, Object> arg : d.args().entrySet()) {
                if (arg.getValue() instanceof String s) {
                    checkTemplate(n.id(), "args." + arg.getKey(), s, nodeIds, errors);
                }
            }
        }
        return errors;
    }

    // ------------------------------------------------------------------
    // SDW-07: gate-bypass invariant
    // ------------------------------------------------------------------

    /**
     * Gate nodes are {@code hitl} nodes. For each gate: enumerate simple paths
     * start → end that avoid the gate. Such a bypass path is legal only if it
     * contains at least one delta-classification edge (edge condition or
     * decision branch referencing the change classification).
     */
    static List<String> validateGateBypass(Map<String, WorkflowDefinition.Node> nodeById,
                                           List<WorkflowDefinition.Edge> edges) {
        List<String> errors = new ArrayList<>();

        Set<String> gates = new HashSet<>();
        for (WorkflowDefinition.Node n : nodeById.values()) {
            if ("hitl".equals(n.type())) gates.add(n.id());
        }
        if (gates.isEmpty()) {
            return errors;
        }

        Set<String> deltaEdges = deltaEdgeKeys(nodeById, edges);

        String start = findSingleNode(nodeById, "start");
        String end = findSingleNode(nodeById, "end");
        if (start == null || end == null) {
            return errors; // structural errors already reported
        }

        for (String gate : gates) {
            List<List<WorkflowDefinition.Edge>> bypassPaths =
                    pathsAvoiding(edges, start, end, gate, 50);
            for (List<WorkflowDefinition.Edge> path : bypassPaths) {
                boolean hasDeltaEdge = path.stream()
                        .anyMatch(e -> deltaEdges.contains(e.source() + "->" + e.target()));
                if (!hasDeltaEdge) {
                    errors.add("Gate-bypass violation (SDW-07): path from '" + start
                            + "' to '" + end + "' skips gate '" + gate
                            + "' without a delta-classification decision branch (via: "
                            + pathNodes(path) + ")");
                }
            }
        }
        return errors;
    }

    private static void checkTemplate(String nodeId, String field, String template,
                                      Set<String> nodeIds, List<String> errors) {
        for (String problem : TemplateResolver.findProblems(template, nodeIds, true)) {
            errors.add("Node " + nodeId + " (" + field + "): " + problem);
        }
    }

    private static void checkCondition(String nodeId, String field, String condition,
                                       Set<String> nodeIds, List<String> errors) {
        if (condition == null || condition.isBlank()) return;
        for (String problem : de.augmentia.qoc.workflowrunner.runner.ConditionEvaluator
                .validateSyntax(condition)) {
            errors.add("Node " + nodeId + " (" + field + "): " + problem);
        }
        for (String problem : TemplateResolver.findConditionProblems(condition, nodeIds)) {
            errors.add("Node " + nodeId + " (" + field + "): " + problem);
        }
    }

    /**
     * Delta edges keyed as {@code source->target}. Sources: (a) plain edges
     * whose condition references the change-classification state keys (the
     * runtime navigator routes on edge conditions) and (b) decision node
     * branches with such conditions (declarative/UI form).
     */
    static Set<String> deltaEdgeKeys(Map<String, WorkflowDefinition.Node> nodeById,
                                     List<WorkflowDefinition.Edge> edges) {
        Set<String> deltaEdges = new HashSet<>();
        for (WorkflowDefinition.Edge e : edges) {
            if (isDeltaCondition(e.condition())) {
                deltaEdges.add(e.source() + "->" + e.target());
            }
        }
        for (WorkflowDefinition.Node n : nodeById.values()) {
            if (!"decision".equals(n.type()) || n.data() == null) continue;
            for (WorkflowDefinition.Branch b : n.data().branches()) {
                if (isDeltaCondition(b.condition())) {
                    deltaEdges.add(n.id() + "->" + b.target());
                }
            }
        }
        return deltaEdges;
    }

    private static boolean isDeltaCondition(String condition) {
        if (condition == null || condition.isBlank()) return false;
        for (String marker : DELTA_CONDITION_MARKERS) {
            if (condition.contains(marker)) return true;
        }
        return false;
    }

    /**
     * Enumerates simple paths from {@code from} to {@code to} avoiding
     * {@code avoid}, bounded by {@code maxPaths}. Process graphs are small, so
     * exhaustive DFS is acceptable.
     */
    static List<List<WorkflowDefinition.Edge>> pathsAvoiding(
            List<WorkflowDefinition.Edge> edges, String from, String to,
            String avoid, int maxPaths) {
        Map<String, List<WorkflowDefinition.Edge>> out = new HashMap<>();
        for (WorkflowDefinition.Edge e : edges) {
            out.computeIfAbsent(e.source(), k -> new ArrayList<>()).add(e);
        }
        List<List<WorkflowDefinition.Edge>> result = new ArrayList<>();
        Deque<WorkflowDefinition.Edge> stack = new ArrayDeque<>();
        Set<String> visited = new HashSet<>();
        visited.add(from);
        dfs(out, from, to, avoid, visited, stack, result, maxPaths);
        return result;
    }

    private static void dfs(Map<String, List<WorkflowDefinition.Edge>> out,
                            String current, String to, String avoid,
                            Set<String> visited, Deque<WorkflowDefinition.Edge> stack,
                            List<List<WorkflowDefinition.Edge>> result, int maxPaths) {
        if (result.size() >= maxPaths) return;
        if (current.equals(to)) {
            result.add(new ArrayList<>(stack));
            return;
        }
        for (WorkflowDefinition.Edge e : out.getOrDefault(current, List.of())) {
            if (e.target().equals(avoid) || visited.contains(e.target())) continue;
            visited.add(e.target());
            stack.push(e);
            dfs(out, e.target(), to, avoid, visited, stack, result, maxPaths);
            stack.pop();
            visited.remove(e.target());
        }
    }

    private static String pathNodes(List<WorkflowDefinition.Edge> path) {
        if (path.isEmpty()) return "?";
        StringBuilder sb = new StringBuilder(path.get(0).source());
        for (WorkflowDefinition.Edge e : path) sb.append(",").append(e.target());
        return sb.toString();
    }

    private static String findSingleNode(Map<String, WorkflowDefinition.Node> nodeById, String type) {
        List<String> ids = nodeById.values().stream()
                .filter(n -> type.equals(n.type()))
                .map(WorkflowDefinition.Node::id)
                .toList();
        return ids.size() == 1 ? ids.get(0) : null;
    }

    // ------------------------------------------------------------------
    // SDW-03: budget binding
    // ------------------------------------------------------------------

    /**
     * Every edge on a cycle must be anchored at a counted node. Anchoring
     * rule: the edge re-enters a counted node ({@code loop}, or {@code hitl}
     * with {@code maxIterations > 1}) at its <em>target</em> — i.e. the cycle
     * passes through the counted node, whose budget bounds how often the
     * cycle can repeat. Edges leaving a counted node are part of that
     * counted iteration and are legal. Unanchored return edges are a
     * validation error.
     */
    static List<String> validateBudgetBinding(Map<String, WorkflowDefinition.Node> nodeById,
                                              List<WorkflowDefinition.Edge> edges) {
        List<String> errors = new ArrayList<>();

        Set<String> countedNodes = countedNodeIds(nodeById);
        Map<String, Set<String>> adj = adjacency(edges);

        // A cycle is legal (budget-anchored) when it passes through at least
        // one counted node. An edge between two uncounted nodes is a
        // violation only if it lies on a cycle that touches no counted node:
        // then that edge would repeat without any budget. If every cycle
        // containing the edge also passes a counted node, the edge is legal
        // (the counted node's budget bounds the repetition).
        for (WorkflowDefinition.Edge e : edges) {
            if (!nodeById.containsKey(e.source()) || !nodeById.containsKey(e.target())) continue;
            if (countedNodes.contains(e.source()) || countedNodes.contains(e.target())) {
                continue; // touches a counted node - fine
            }
            if (!reachable(adj, e.target(), e.source())) {
                continue; // not on any cycle - fine
            }
            if (cycleThroughEdgeHasCountedNode(adj, countedNodes, e)) {
                continue; // every cycle through this edge is anchored - fine
            }
            errors.add("Budget-binding violation (SDW-03): edge '" + e.source()
                    + "' -> '" + e.target() + "' lies on a cycle that touches no counted "
                    + "node (loop or hitl with maxIterations > 1); it can repeat without a budget");
        }
        return errors;
    }

    /**
     * True when every cycle that passes through edge {@code e} also passes a
     * counted node. Implemented as: for the path target → … → source (closing
     * the cycle through e), every simple path from target back to source must
     * contain an edge touching a counted node.
     */
    private static boolean cycleThroughEdgeHasCountedNode(Map<String, Set<String>> adj,
                                                          Set<String> countedNodes,
                                                          WorkflowDefinition.Edge e) {
        return allPathsTouchCounted(adj, countedNodes, e.target(), e.source(),
                new HashSet<>(Set.of(e.target())), false);
    }

    /**
     * Returns true when every simple path from {@code from} to {@code to}
     * touches a counted node (edge or node). Empty result (no path) also
     * returns true — then the edge is not on a cycle at all.
     */
    private static boolean allPathsTouchCounted(Map<String, Set<String>> adj,
                                                Set<String> countedNodes,
                                                String from, String to,
                                                Set<String> visited, boolean sawCounted) {
        boolean anyPath = false;
        for (String next : adj.getOrDefault(from, Set.of())) {
            boolean countedHere = sawCounted || countedNodes.contains(from)
                    || countedNodes.contains(next);
            if (next.equals(to)) {
                anyPath = true;
                if (!countedHere) return false; // found an uncounted cycle path
                continue;
            }
            if (visited.add(next)) {
                anyPath = true;
                if (!allPathsTouchCounted(adj, countedNodes, next, to, visited, countedHere)) {
                    return false;
                }
                visited.remove(next);
            }
        }
        return !anyPath || true; // all paths counted (or no path at all)
    }

    static Set<String> countedNodeIds(Map<String, WorkflowDefinition.Node> nodeById) {
        Set<String> counted = new HashSet<>();
        for (WorkflowDefinition.Node n : nodeById.values()) {
            if ("loop".equals(n.type())) {
                counted.add(n.id());
            } else if ("hitl".equals(n.type()) && n.data() != null
                    && n.data().maxIterations() > 1) {
                counted.add(n.id());
            } else if ("agent".equals(n.type()) && n.data() != null
                    && n.data().maxIterations() > 1) {
                counted.add(n.id());
            } else if ("decision".equals(n.type()) && n.data() != null
                    && n.data().maxIterations() > 1) {
                counted.add(n.id());
            }
        }
        return counted;
    }

    static Map<String, Set<String>> adjacency(List<WorkflowDefinition.Edge> edges) {
        Map<String, Set<String>> adj = new HashMap<>();
        for (WorkflowDefinition.Edge e : edges) {
            adj.computeIfAbsent(e.source(), k -> new HashSet<>()).add(e.target());
        }
        return adj;
    }

    /**
     * Returns node IDs that lie on at least one cycle where NO cycle through
     * the node passes a counted node ({@code loop}, or {@code hitl} with
     * {@code maxIterations > 1}). Nodes without any cycle are not reported.
     */
    static List<String> unanchoredCycles(Map<String, WorkflowDefinition.Node> nodeById,
                                         List<WorkflowDefinition.Edge> edges) {
        Set<String> countedNodes = countedNodeIds(nodeById);
        Map<String, Set<String>> adj = adjacency(edges);

        List<String> unanchored = new ArrayList<>();
        for (String nodeId : nodeById.keySet()) {
            if (onUnanchoredCycle(adj, countedNodes, nodeId)) {
                unanchored.add(nodeId);
            }
        }
        return unanchored;
    }

    private static boolean onUnanchoredCycle(Map<String, Set<String>> adj,
                                             Set<String> countedNodes, String nodeId) {
        Result r = new Result();
        dfsCycles(adj, countedNodes, nodeId, nodeId,
                new HashSet<>(Set.of(nodeId)), false, r);
        // Report only if a cycle exists through the node and no such cycle is
        // budget-anchored.
        return r.foundCycle && !r.foundCountedCycle;
    }

    private static final class Result {
        boolean foundCycle;
        boolean foundCountedCycle;
    }

    private static void dfsCycles(Map<String, Set<String>> adj, Set<String> countedNodes,
                                  String start, String current, Set<String> visited,
                                  boolean sawCountedEdge, Result r) {
        for (String next : adj.getOrDefault(current, Set.of())) {
            boolean countedEdge = countedNodes.contains(current)
                    || countedNodes.contains(next);
            boolean anyCounted = sawCountedEdge || countedEdge;
            if (next.equals(start)) {
                r.foundCycle = true;
                if (anyCounted) r.foundCountedCycle = true;
                continue;
            }
            if (r.foundCountedCycle) {
                return; // already proven: at least one cycle through start is anchored
            }
            if (visited.add(next)) {
                dfsCycles(adj, countedNodes, start, next, visited, anyCounted, r);
                visited.remove(next);
            }
        }
    }

    private static boolean reachable(Map<String, Set<String>> adj, String from, String to) {
        if (from.equals(to)) return true;
        Deque<String> stack = new ArrayDeque<>();
        Set<String> seen = new HashSet<>();
        stack.push(from);
        seen.add(from);
        while (!stack.isEmpty()) {
            String cur = stack.pop();
            for (String next : adj.getOrDefault(cur, Set.of())) {
                if (next.equals(to)) return true;
                if (seen.add(next)) stack.push(next);
            }
        }
        return false;
    }

}
