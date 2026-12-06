package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.qoc.workflowrunner.generate.GenerateConfig;
import de.augmentia.qoc.workflowrunner.generate.WorkflowPersistenceService;
import de.augmentia.qoc.workflowrunner.generate.WorkflowPlanCompiler;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalog;
import de.augmentia.qoc.workflowrunner.store.AgentStorePort;
import de.augmentia.qoc.workflowrunner.store.WorkflowDefinitionStore;
import de.augmentia.qoc.workflowrunner.store.WorkflowJson;

import java.util.*;

/** Workflow authoring nodes (plan build / persist), extracted from the dispatcher. */
final class WorkflowAuthoringHandlers {

    private final WorkflowDefinitionStore store;
    private final AgentStorePort agentStore;
    private final NodeTypeCatalog catalog;

    WorkflowAuthoringHandlers(WorkflowDefinitionStore store, AgentStorePort agentStore,
                              NodeTypeCatalog catalog) {
        this.store = store;
        this.agentStore = agentStore;
        this.catalog = catalog;
    }

    NodeResult handleWorkflowPlanBuild(WorkflowDefinition.Node node, WorkflowDefinition def,
                                       WorkflowContext ctx, String input) {
        String raw = input;
        List<String> incoming = TopologicalSort.incomingSources(def, node.id());
        if (incoming.size() == 1) {
            Object pred = ctx.getNodeOutput(incoming.get(0));
            if (pred != null) raw = asPlanText(pred);
        }
        if (raw == null || raw.isBlank()) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("status", "INVALID");
            out.put("errors", List.of("planner reply is empty"));
            out.put("warnings", List.of());
            ctx.setNodeOutput(node.id(), out);
            return new NodeResult("workflow plan invalid", out);
        }

        String workflowId = generatedWorkflowId(ctx);
        Map<String, Object> opts = node.data().args() == null ? Map.of() : node.data().args();
        String loopRef = str(opts.get("loopRef"), "");
        if (!loopRef.isBlank()) {
            int retries = GenerateConfig.maxRetries();
            Object initial = ctx.getInitialInput();
            if (initial instanceof Map<?, ?> map && map.get("max_retries") instanceof Number n) {
                retries = Math.max(1, n.intValue());
            }
            ctx.setState("maxIterations:" + loopRef, retries);
        }
        WorkflowPlanCompiler.BuildResult result = new WorkflowPlanCompiler(WorkflowJson.mapper())
                .compile(raw, workflowId, GenerateConfig.maxSteps());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", result.status().name());
        if (result.workflow() != null) out.put("workflow", result.workflow());
        out.put("errors", result.errors());
        out.put("warnings", result.warnings());
        ctx.setNodeOutput(node.id(), out);
        return new NodeResult(result.valid() ? "workflow plan valid" : "workflow plan invalid", out);
    }

    NodeResult handleWorkflowPersist(WorkflowDefinition.Node node, WorkflowDefinition def,
                                     WorkflowContext ctx, String input) {
        Map<String, Object> opts = node.data().args() == null ? Map.of() : node.data().args();
        String workflowRef = str(opts.get("workflowRef"), "n_plan_build");
        String warningsRef = str(opts.get("warningsRef"), "");

        Map<String, Object> plan = asMap(scopedNodeOutput(ctx, workflowRef));
        if (plan.isEmpty()) plan = asMap(input);
        String status = str(plan.get("status"), "");
        if (!"VALID".equalsIgnoreCase(status)) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("status", "SKIPPED");
            out.put("reason", "plan is not valid");
            out.put("warnings", extractWarnings(plan));
            ctx.setNodeOutput(node.id(), out);
            return new NodeResult("workflow not persisted", out);
        }

        Object workflowValue = plan.get("workflow");
        WorkflowDefinition generated;
        try {
            generated = WorkflowJson.mapper().convertValue(workflowValue, WorkflowDefinition.class);
        } catch (RuntimeException e) {
            return NodeResult.failed("WORKFLOW_BUILD_MISSING",
                    "cannot read generated workflow: " + e.getMessage());
        }
        if (generated == null) {
            return NodeResult.failed("WORKFLOW_BUILD_MISSING", "generated workflow is missing");
        }

        String workflowId = generatedWorkflowId(ctx);
        if (!workflowId.equals(generated.id())) {
            generated = new WorkflowDefinition(workflowId, generated.name(), generated.version(),
                    generated.status(), generated.nodes(), generated.edges(), generated.agents(),
                    generated.ownerId(), generated.systemPrompt(), generated.inputSchema());
        }

        boolean persist = true;
        Object initial = ctx.getInitialInput();
        if (initial instanceof Map<?, ?> initialMap && initialMap.get("persist") instanceof Boolean b) {
            persist = b;
        }

        List<String> warnings = new ArrayList<>(extractWarnings(plan));
        if (!warningsRef.isBlank()) {
            warnings.addAll(extractWarnings(scopedNodeOutput(ctx, warningsRef)));
        }

        Map<String, Object> out = new LinkedHashMap<>();
        if (!persist) {
            out.put("status", "SKIPPED");
            out.put("workflowId", workflowId);
            out.put("workflow", generated);
            out.put("warnings", warnings);
            ctx.setNodeOutput(node.id(), out);
            return new NodeResult("workflow not persisted", out);
        }

        try {
            WorkflowDefinition saved = new WorkflowPersistenceService(store, agentStore).persist(generated);
            out.put("status", "PERSISTED");
            out.put("workflowId", saved.id());
            out.put("workflow", saved);
            out.put("warnings", warnings);
            ctx.setNodeOutput(node.id(), out);
            return new NodeResult("workflow persisted", out);
        } catch (RuntimeException e) {
            return NodeResult.failed("WORKFLOW_PERSIST_FAILED",
                    "cannot persist workflow: " + e.getMessage());
        }
    }

    private static String generatedWorkflowId(WorkflowContext ctx) {
        Object existing = ctx.getState("generatedWorkflowId");
        if (existing != null && !existing.toString().isBlank()) return existing.toString();
        String id = "";
        Object initial = ctx.getInitialInput();
        if (initial instanceof Map<?, ?> map) {
            Object configured = map.get("workflow_id");
            if (configured != null) id = configured.toString().trim();
        }
        if (id.isBlank()) id = "wf-" + UUID.randomUUID().toString().substring(0, 8);
        ctx.setState("generatedWorkflowId", id);
        return id;
    }

    private static String asPlanText(Object value) {
        if (value == null) return "";
        if (value instanceof Map<?, ?> || value instanceof java.util.Collection<?>) {
            try {
                return WorkflowJson.mapper().writeValueAsString(value);
            } catch (Exception e) {
                return String.valueOf(value);
            }
        }
        return String.valueOf(value);
    }

    private static Map<String, Object> asMap(Object value) {
        if (value instanceof Map<?, ?> map) return mapOpt(map);
        if (value instanceof String text && text.strip().startsWith("{")) {
            try {
                @SuppressWarnings("unchecked")
                Map<String, Object> parsed = WorkflowJson.mapper().readValue(text, Map.class);
                return parsed == null ? Map.of() : parsed;
            } catch (Exception ignored) {
                return Map.of();
            }
        }
        return Map.of();
    }

    private static List<String> extractWarnings(Object value) {
        if (value instanceof String text && text.strip().startsWith("{")) {
            return extractWarnings(asMap(text));
        }
        Object warnings = value;
        if (value instanceof Map<?, ?> map) warnings = map.get("warnings");
        if (!(warnings instanceof java.util.Collection<?> collection)) return List.of();
        List<String> result = new ArrayList<>();
        for (Object item : collection) {
            if (item != null && !item.toString().isBlank()) result.add(item.toString());
        }
        return result;
    }

    private static Object scopedNodeOutput(WorkflowContext ctx, String localId) {
        Object direct = ctx.getNodeOutput(localId);
        if (direct != null) return direct;
        String current = ctx.getCurrentNodeId();
        if (current == null || current.isBlank()) return null;
        String prefix = current;
        int slash;
        while ((slash = prefix.lastIndexOf('/')) > 0) {
            prefix = prefix.substring(0, slash);
            Object value = ctx.getNodeOutput(prefix + "/" + localId);
            if (value != null) return value;
        }
        return null;
    }

    private static String str(Object o, String dflt) {
        return o instanceof String s && !s.isBlank() ? s : dflt;
    }

    private static Map<String, Object> mapOpt(Map<?, ?> map) {
        if (map == null) return Map.of();
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (entry.getKey() != null) out.put(String.valueOf(entry.getKey()), entry.getValue());
        }
        return out;
    }
}
