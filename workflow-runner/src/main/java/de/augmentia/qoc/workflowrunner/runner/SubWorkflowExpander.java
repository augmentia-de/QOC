package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.store.WorkflowDefinitionStore;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Flattens sub-workflow nodes into the parent workflow.
 * Sub-workflow nodes (type="subworkflow") are replaced by their inlined
 * child nodes, with IDs prefixed by the sub-workflow node id.
 * Edges are remapped to use prefixed IDs.
 * Max nesting depth: 5.
 */
public class SubWorkflowExpander {

    private static final int MAX_DEPTH = 5;

    private final WorkflowDefinitionStore store;

    public SubWorkflowExpander(WorkflowDefinitionStore store) {
        this.store = store;
    }

    public WorkflowDefinition expand(WorkflowDefinition wf) {
        List<WorkflowDefinition.Node> flatNodes = new ArrayList<>();
        List<WorkflowDefinition.Edge> flatEdges = new ArrayList<>();
        Map<String, String> alias = new HashMap<>();          // subworkflow -> exit (end) node
        Map<String, String> startAlias = new HashMap<>();     // subworkflow -> entry (start) node
        List<WorkflowDefinition.Agent> collectedAgents = new ArrayList<>(wf.agents());

        expandWorkflow(wf, "", 0, flatNodes, flatEdges, alias, startAlias, collectedAgents,
                Map.of(), null, List.of());

        // Second pass: references to a sub-workflow node itself must resolve to
        // its expanded exit node (the node that actually carries the output).
        for (int i = 0; i < flatNodes.size(); i++) {
            WorkflowDefinition.Node n = flatNodes.get(i);
            flatNodes.set(i, new WorkflowDefinition.Node(
                    n.id(), n.type(), n.position(), replaceAliasData(n.data(), alias)));
        }
        for (int i = 0; i < flatEdges.size(); i++) {
            WorkflowDefinition.Edge e = flatEdges.get(i);
            flatEdges.set(i, new WorkflowDefinition.Edge(
                    e.id(), e.source(), e.target(), e.type(),
                    replaceAlias(e.condition(), alias), e.sourceHandle(), e.targetHandle()));
        }

        // Remap edges: a sub-workflow node used as a SOURCE continues from its
        // exit (end) node; used as a TARGET enters via its entry (start) node.
        List<WorkflowDefinition.Edge> rewrittenEdges = new ArrayList<>();
        for (WorkflowDefinition.Edge e : flatEdges) {
            String src = resolveSource(e.source(), alias);
            String tgt = resolveTarget(e.target(), alias, startAlias);
            rewrittenEdges.add(new WorkflowDefinition.Edge(
                    e.id(), src, tgt, e.type(), e.condition(),
                    e.sourceHandle(), e.targetHandle()));
        }

        // A sub-workflow may have several end nodes (success / failure). The
        // parent edges are wired only to the primary exit, so an alternate end
        // would silently terminate the whole parent workflow. Duplicate the
        // parent's outgoing edges onto every alternate end; their conditions
        // (typically status/gate_status) then decide the real route.
        java.util.Map<String, java.util.List<String>> subEnds = new java.util.LinkedHashMap<>();
        collectSubworkflowEnds(wf, "", subEnds);
        java.util.List<WorkflowDefinition.Edge> withAlternateEnds = new ArrayList<>(rewrittenEdges);
        for (java.util.Map.Entry<String, java.util.List<String>> entry : subEnds.entrySet()) {
            String primary = alias.get(entry.getKey());
            if (primary == null) continue;
            java.util.List<WorkflowDefinition.Edge> parentEdges = rewrittenEdges.stream()
                    .filter(e -> e.source().equals(primary)).toList();
            if (parentEdges.isEmpty()) continue;
            for (String end : entry.getValue()) {
                if (end.equals(primary)) continue;
                for (WorkflowDefinition.Edge e : parentEdges) {
                    withAlternateEnds.add(new WorkflowDefinition.Edge(
                            e.id() + "@end:" + end, end, e.target(), e.type(),
                            e.condition(), e.sourceHandle(), e.targetHandle()));
                }
            }
        }
        rewrittenEdges = withAlternateEnds;

        // Deduplicate agents by id
        List<WorkflowDefinition.Agent> agents = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (WorkflowDefinition.Agent a : collectedAgents) {
            if (seen.add(a.id())) agents.add(a);
        }

        return new WorkflowDefinition(
                wf.id(), wf.name(), wf.version(), wf.status(),
                flatNodes, rewrittenEdges, agents, wf.ownerId(), wf.systemPrompt(), wf.inputSchema()
        );
    }

    private void expandWorkflow(WorkflowDefinition wf, String prefix, int depth,
                               List<WorkflowDefinition.Node> outNodes,
                               List<WorkflowDefinition.Edge> outEdges,
                               Map<String, String> alias,
                               Map<String, String> startAlias,
                               List<WorkflowDefinition.Agent> collectedAgents,
                               Map<String, Object> inheritedArgs,
                               Object inheritedInput,
                               List<String> inheritedContextRefs) {
        if (depth > MAX_DEPTH) {
            throw new IllegalStateException("subworkflow nesting exceeds " + MAX_DEPTH);
        }

        // Local node IDs are the references that conditions and ${...}
        // templates inside this workflow may use. After inlining they must be
        // rewritten to the prefixed IDs, otherwise every nested condition
        // silently fails and the engine falls back to the first edge.
        List<String> localIds = new ArrayList<>();
        for (WorkflowDefinition.Node candidate : wf.nodes()) {
            if (candidate.id() != null && !candidate.id().isBlank()) {
                localIds.add(candidate.id());
            }
        }

        // Expand nodes
        for (WorkflowDefinition.Node node : wf.nodes()) {
            String id = prefix.isEmpty() ? node.id() : prefix + "/" + node.id();

            if ("subworkflow".equals(node.type())) {
                String ref = (node.data() != null) ? node.data().workflowRef() : "";
                WorkflowDefinition subWf = store.get(ref);
                if (subWf == null) {
                    throw new IllegalArgumentException("Sub-workflow not found: " + ref);
                }
                // Merge agents from sub-workflow
                if (subWf.agents() != null) collectedAgents.addAll(subWf.agents());
                // The recursive call adds the sub-workflow's nodes and edges
                // with the correct prefix and resolves its local references.
                Map<String, Object> subArgs = new java.util.LinkedHashMap<>(inheritedArgs);
                // Only an explicitly configured task overrides the natural
                // data flow into a sub-workflow. Nested sub-workflows without
                // args.input continue with their predecessor's output.
                Object subInput = null;
                if (node.data() != null && node.data().args() != null) {
                    Map<String, Object> configured = new java.util.LinkedHashMap<>(node.data().args());
                    if (configured.containsKey("input")) {
                        subInput = configured.remove("input");
                    }
                    subArgs.putAll(configured);
                }
                List<String> childContextRefs = new ArrayList<>(inheritedContextRefs);
                if (node.data() != null) {
                    for (String contextRef : node.data().contextRefs()) {
                        if (contextRef == null || contextRef.isBlank()) continue;
                        String resolvedRef = prefix.isEmpty() ? contextRef : prefix + "/" + contextRef;
                        if (!childContextRefs.contains(resolvedRef)) childContextRefs.add(resolvedRef);
                    }
                }
                expandWorkflow(subWf, id, depth + 1, outNodes, outEdges, alias, startAlias,
                        collectedAgents, subArgs, subInput, childContextRefs);
                alias.put(id, id + "/" + resolveExitNode(subWf));
                startAlias.put(id, id + "/start");
                continue;
            }

            Map<String, Object> nodeArgs = new java.util.LinkedHashMap<>(inheritedArgs);
            if (node.data() != null && node.data().args() != null) {
                nodeArgs.putAll(node.data().args());
            }
            if ("start".equals(node.type()) && inheritedInput != null) {
                nodeArgs.put("input", inheritedInput);
            }
            WorkflowDefinition.NodeData mergedData = withArgs(node.data(), nodeArgs);
            mergedData = withContextRefs(mergedData, inheritedContextRefs);
            outNodes.add(new WorkflowDefinition.Node(
                    id, node.type(), node.position(),
                    rewriteNodeData(mergedData, prefix, localIds)));
        }

        // Add edges (prefixed, condition references resolved).
        for (WorkflowDefinition.Edge e : wf.edges()) {
            String src = prefix.isEmpty() ? e.source() : prefix + "/" + e.source();
            String tgt = prefix.isEmpty() ? e.target() : prefix + "/" + e.target();
            outEdges.add(new WorkflowDefinition.Edge(
                    e.id(), src, tgt, e.type(),
                    rewriteReferences(e.condition(), prefix, localIds),
                    e.sourceHandle(), e.targetHandle()));
        }
    }

    /**
     * Rewrites node-ID references inside conditions and templates so an
     * inlined sub-workflow keeps its semantics. Only references to nodes of
     * the current scope are touched; {@code state.*}, {@code lastResult} and
     * plain literals remain unchanged.
     */
    private static String rewriteReferences(String text, String prefix, List<String> localIds) {
        if (text == null || text.isBlank() || localIds.isEmpty()) return text;
        String result = text;
        for (String localId : localIds) {
            if (localId == null || localId.isBlank()) continue;
            String prefixed = prefix.isEmpty() ? localId : prefix + "/" + localId;
            if (prefixed.equals(localId)) continue;
            // Bare node.output references cover both conditions and
            // ${node.output...} templates. The whole-node form ${node} is
            // handled afterwards so the bare replacement cannot run twice.
            result = result.replace(localId + ".output", prefixed + ".output");
            result = result.replace("${" + localId + "}", "${" + prefixed + "}");
        }
        return result;
    }

    private static WorkflowDefinition.NodeData rewriteNodeData(
            WorkflowDefinition.NodeData data, String prefix, List<String> localIds) {
        if (data == null || prefix.isEmpty()) return data;

        String exitCondition = rewriteReferences(data.exitCondition(), prefix, localIds);
        List<WorkflowDefinition.Branch> branches = data.branches();
        if (branches != null && !branches.isEmpty()) {
            List<WorkflowDefinition.Branch> rewritten = new ArrayList<>(branches.size());
            for (WorkflowDefinition.Branch b : branches) {
                String target = b.target();
                if (target != null && localIds.contains(target)) {
                    target = prefix + "/" + target;
                }
                rewritten.add(new WorkflowDefinition.Branch(
                        b.branchId(),
                        rewriteReferences(b.condition(), prefix, localIds),
                        target));
            }
            branches = rewritten;
        }

        String defaultTarget = data.defaultTarget();
        if (defaultTarget != null && localIds.contains(defaultTarget)) {
            defaultTarget = prefix + "/" + defaultTarget;
        }

        List<String> contextRefs = data.contextRefs();
        if (contextRefs != null && !contextRefs.isEmpty()) {
            List<String> rewritten = new ArrayList<>(contextRefs.size());
            for (String ref : contextRefs) {
                rewritten.add(localIds.contains(ref) ? prefix + "/" + ref : ref);
            }
            contextRefs = rewritten;
        }

        Map<String, Object> args = rewriteArgs(data.args(), prefix, localIds);

        return new WorkflowDefinition.NodeData(
                data.title(), data.agentRef(), data.requiresHumanApproval(), data.assignee(),
                data.maxIterations(), exitCondition, data.bodySteps(), data.joinType(), data.joinN(),
                branches, defaultTarget, data.workflowRef(), data.responseSchema(),
                data.mcpServer(), data.mcpTool(), args, data.jsonOutput(),
                data.outputContract(), contextRefs, data.strict(), data.verifyOnStop(),
                data.extraFields());
    }

    private static Map<String, Object> rewriteArgs(
            Map<String, Object> args, String prefix, List<String> localIds) {
        if (args == null || args.isEmpty()) return args;
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : args.entrySet()) {
            out.put(entry.getKey(), rewriteValue(entry.getValue(), prefix, localIds));
        }
        return out;
    }

    private static Object rewriteValue(Object value, String prefix, List<String> localIds) {
        if (value instanceof String text) return rewriteReferences(text, prefix, localIds);
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> nested = new java.util.LinkedHashMap<>();
            for (Map.Entry<?, ?> e : map.entrySet()) {
                nested.put(String.valueOf(e.getKey()), rewriteValue(e.getValue(), prefix, localIds));
            }
            return nested;
        }
        if (value instanceof java.util.Collection<?> collection) {
            List<Object> out = new ArrayList<>(collection.size());
            for (Object item : collection) out.add(rewriteValue(item, prefix, localIds));
            return out;
        }
        return value;
    }

    private static WorkflowDefinition.NodeData withArgs(
            WorkflowDefinition.NodeData data, Map<String, Object> args) {
        if (data == null) return null;
        if (args == null || args.isEmpty()) return data;
        return new WorkflowDefinition.NodeData(
                data.title(), data.agentRef(), data.requiresHumanApproval(), data.assignee(),
                data.maxIterations(), data.exitCondition(), data.bodySteps(), data.joinType(),
                data.joinN(), data.branches(), data.defaultTarget(), data.workflowRef(),
                data.responseSchema(), data.mcpServer(), data.mcpTool(), args,
                data.jsonOutput(), data.outputContract(), data.contextRefs(), data.strict(),
                data.verifyOnStop(), data.extraFields());
    }

    private static WorkflowDefinition.NodeData withContextRefs(
            WorkflowDefinition.NodeData data, List<String> inherited) {
        if (data == null || inherited == null || inherited.isEmpty()) return data;
        List<String> merged = new ArrayList<>(data.contextRefs());
        for (String ref : inherited) {
            if (ref != null && !ref.isBlank() && !merged.contains(ref)) merged.add(ref);
        }
        return new WorkflowDefinition.NodeData(
                data.title(), data.agentRef(), data.requiresHumanApproval(), data.assignee(),
                data.maxIterations(), data.exitCondition(), data.bodySteps(), data.joinType(),
                data.joinN(), data.branches(), data.defaultTarget(), data.workflowRef(),
                data.responseSchema(), data.mcpServer(), data.mcpTool(), data.args(),
                data.jsonOutput(), data.outputContract(), merged, data.strict(),
                data.verifyOnStop(), data.extraFields());
    }

    /** Replaces references to a sub-workflow node with its expanded exit node. */
    private static String replaceAlias(String text, Map<String, String> alias) {
        if (text == null || text.isBlank() || alias.isEmpty()) return text;
        String result = text;
        for (Map.Entry<String, String> entry : alias.entrySet()) {
            String key = entry.getKey();
            String exit = entry.getValue();
            if (key == null || exit == null || key.equals(exit)) continue;
            result = result.replace("${" + key + ".output", "${" + exit + ".output");
            result = result.replace("${" + key + "}", "${" + exit + "}");
            result = result.replace(key + ".output", exit + ".output");
        }
        return result;
    }

    private static WorkflowDefinition.NodeData replaceAliasData(
            WorkflowDefinition.NodeData data, Map<String, String> alias) {
        if (data == null || alias.isEmpty()) return data;
        List<WorkflowDefinition.Branch> branches = data.branches();
        if (branches != null && !branches.isEmpty()) {
            List<WorkflowDefinition.Branch> rewritten = new ArrayList<>(branches.size());
            for (WorkflowDefinition.Branch b : branches) {
                rewritten.add(new WorkflowDefinition.Branch(
                        b.branchId(), replaceAlias(b.condition(), alias),
                        replaceAlias(b.target(), alias)));
            }
            branches = rewritten;
        }
        List<String> contextRefs = data.contextRefs();
        if (contextRefs != null && !contextRefs.isEmpty()) {
            List<String> rewritten = new ArrayList<>(contextRefs.size());
            for (String ref : contextRefs) rewritten.add(replaceAlias(ref, alias));
            contextRefs = rewritten;
        }
        return new WorkflowDefinition.NodeData(
                data.title(), data.agentRef(), data.requiresHumanApproval(), data.assignee(),
                data.maxIterations(), replaceAlias(data.exitCondition(), alias),
                data.bodySteps(), data.joinType(), data.joinN(), branches,
                replaceAlias(data.defaultTarget(), alias), data.workflowRef(),
                data.responseSchema(), data.mcpServer(), data.mcpTool(),
                replaceAliasArgs(data.args(), alias), data.jsonOutput(),
                data.outputContract(), contextRefs, data.strict(), data.verifyOnStop(),
                data.extraFields());
    }

    private static Map<String, Object> replaceAliasArgs(
            Map<String, Object> args, Map<String, String> alias) {
        if (args == null || args.isEmpty()) return args;
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : args.entrySet()) {
            out.put(entry.getKey(), replaceAliasValue(entry.getValue(), alias));
        }
        return out;
    }

    private static Object replaceAliasValue(Object value, Map<String, String> alias) {
        if (value instanceof String text) return replaceAlias(text, alias);
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> nested = new java.util.LinkedHashMap<>();
            for (Map.Entry<?, ?> e : map.entrySet()) {
                nested.put(String.valueOf(e.getKey()), replaceAliasValue(e.getValue(), alias));
            }
            return nested;
        }
        if (value instanceof java.util.Collection<?> collection) {
            List<Object> out = new ArrayList<>(collection.size());
            for (Object item : collection) out.add(replaceAliasValue(item, alias));
            return out;
        }
        return value;
    }

    /** Collects every end node (prefixed) of every sub-workflow node. */
    private void collectSubworkflowEnds(WorkflowDefinition wf, String prefix,
                                        java.util.Map<String, java.util.List<String>> out) {
        for (WorkflowDefinition.Node node : wf.nodes()) {
            if (!"subworkflow".equals(node.type()) || node.data() == null) continue;
            String id = prefix.isEmpty() ? node.id() : prefix + "/" + node.id();
            WorkflowDefinition subWf = store.get(node.data().workflowRef());
            if (subWf == null) continue;
            java.util.List<String> ends = new ArrayList<>();
            for (WorkflowDefinition.Node child : subWf.nodes()) {
                if ("end".equals(child.type())) ends.add(id + "/" + child.id());
            }
            out.put(id, ends);
            collectSubworkflowEnds(subWf, id, out);
        }
    }

    private static String resolveExitNode(WorkflowDefinition subWf) {
        java.util.List<String> endIds = new java.util.ArrayList<>();
        for (WorkflowDefinition.Node n : subWf.nodes()) {
            if ("end".equals(n.type())) endIds.add(n.id());
        }
        if (endIds.isEmpty()) return "end";
        for (String e : endIds) {
            if (e.toLowerCase().contains("success")) return e;
        }
        return endIds.get(0);
    }

    private String resolveSource(String id, Map<String, String> alias) {
        String current = id;
        for (int i = 0; i <= MAX_DEPTH + 2; i++) {
            String next = alias.get(current);
            if (next == null || next.equals(current)) {
                return current;
            }
            current = next;
        }
        return current;
    }

    private String resolveTarget(String id, Map<String, String> alias, Map<String, String> startAlias) {
        if (startAlias.containsKey(id)) {
            return startAlias.get(id);
        }
        String current = id;
        for (int i = 0; i <= MAX_DEPTH + 2; i++) {
            String next = alias.get(current);
            if (next == null || next.equals(current)) {
                return current;
            }
            current = next;
        }
        return current;
    }

    private String resolve(String id, Map<String, String> alias) {
        String current = id;
        for (int i = 0; i <= MAX_DEPTH + 2; i++) {
            String next = alias.get(current);
            if (next == null || next.equals(current)) {
                return current;
            }
            current = next;
        }
        return current;
    }
}
