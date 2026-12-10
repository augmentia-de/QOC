package de.augmentia.qoc.host.http;

import com.fasterxml.jackson.databind.ObjectMapper;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.http.DurableApprovalSource;
import de.augmentia.oc.engine.http.DurableQuestionSource;
import de.augmentia.oc.engine.http.Engine;
import de.augmentia.oc.engine.http.NodeTypeCatalogService;
import de.augmentia.oc.engine.http.SessionAccessGuard;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.model.WorkflowDocument;
import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.runner.HitlAssignee;
import de.augmentia.qoc.workflowrunner.runner.JournalWorkflowEventSink;
import de.augmentia.qoc.workflowrunner.runner.WorkflowExecution;
import de.augmentia.qoc.workflowrunner.runner.WorkflowExecutor;
import de.augmentia.qoc.workflowrunner.runner.WorkflowRunControl;
import de.augmentia.qoc.workflowrunner.runner.WorkflowRunJournal;
import de.augmentia.qoc.workflowrunner.runner.WorkflowRunSnapshot;
import de.augmentia.qoc.workflowrunner.store.AgentStorePort;
import de.augmentia.qoc.workflowrunner.store.WorkflowDefinitionStore;
import de.augmentia.qoc.workflowrunner.store.WorkflowDocuments;
import de.augmentia.qoc.workflowrunner.store.WorkflowJson;
import de.augmentia.qoc.workflowrunner.validation.GraphCompiler;
import de.augmentia.qoc.workflowrunner.validation.GraphSemanticsValidator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Native port of the Quarkus {@code WorkflowResource}: workflow CRUD,
 * validation, generation, execution, runs, resume/terminate and the durable
 * HITL task inbox.
 */
@RestController
@RequestMapping("/api")
public class WorkflowController {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final Engine engine;
    private final ObjectProvider<NodeContributor> nodeContributors;
    private final WorkflowDefinitionStore store;
    private final AgentStorePort agentStore;
    private final SessionAccessGuard accessGuard;
    private final NodeTypeCatalogService nodeTypeCatalogService;
    private final DurableQuestionSource questionSource;
    private final DurableApprovalSource approvalSource;
    private final boolean adminOnlyAuthoring;
    private final String contextDefaultTask;

    public WorkflowController(Engine engine, ObjectProvider<NodeContributor> nodeContributors,
            WorkflowDefinitionStore store, AgentStorePort agentStore, SessionAccessGuard accessGuard,
            NodeTypeCatalogService nodeTypeCatalogService, DurableQuestionSource questionSource,
            DurableApprovalSource approvalSource,
            @Value("${engine.workflow.authoring.admin-only:true}") boolean adminOnlyAuthoring,
            @Value("${engine.context.default-task:start}") String contextDefaultTask) {
        this.engine = engine;
        this.nodeContributors = nodeContributors;
        this.store = store;
        this.agentStore = agentStore;
        this.accessGuard = accessGuard;
        this.nodeTypeCatalogService = nodeTypeCatalogService;
        this.questionSource = questionSource;
        this.approvalSource = approvalSource;
        this.adminOnlyAuthoring = adminOnlyAuthoring;
        this.contextDefaultTask = contextDefaultTask;
    }

    private ResponseEntity<Object> requireAdmin() {
        if (adminOnlyAuthoring && accessGuard != null && !accessGuard.isAdmin()) {
            return ResponseEntity.status(403).body(Map.of(
                    "_tag", "Forbidden", "message", "admin role required"));
        }
        return null;
    }

    private WorkflowExecution executeTransient(WorkflowDefinition definition, String input, String user) {
        if (accessGuard != null) {
            de.augmentia.oc.engine.core.model.Principal principal = accessGuard.currentPrincipal();
            if (principal != null && principal.id() != null && !principal.id().isBlank()
                    && !"anonymous".equals(principal.id())) {
                return executor().executeRun(definition, input, principal, null, "", "", false);
            }
        }
        return executor().executeRunTransient(definition, input, user);
    }

    private String resolveOwner(WorkflowDefinition existing, String requested) {
        String user = accessGuard == null ? null : accessGuard.currentUser();
        boolean admin = accessGuard != null && accessGuard.isAdmin();
        if (existing == null) {
            if (admin && requested != null && !requested.isBlank()) return requested;
            return user == null ? "" : user;
        }
        if (admin && requested != null && !requested.isBlank() && !requested.equals(existing.ownerId())) {
            return requested;
        }
        return existing.ownerId() == null ? "" : existing.ownerId();
    }

    private static WorkflowDefinition withOwner(WorkflowDefinition definition, String owner) {
        return new WorkflowDefinition(definition.id(), definition.name(), definition.version(),
                definition.status(), definition.nodes(), definition.edges(), definition.agents(),
                owner == null ? "" : owner, definition.systemPrompt(), definition.inputSchema());
    }

    @GetMapping("/workflows")
    public ResponseEntity<Object> listWorkflows() {
        String user = accessGuard == null ? null : accessGuard.currentUser();
        boolean admin = accessGuard != null && accessGuard.isAdmin();
        return ResponseEntity.ok(Map.of("workflows", store.listVisible(user, admin)));
    }

    @PostMapping("/workflows")
    public ResponseEntity<Object> createWorkflow(@RequestBody(required = false) Map<String, Object> request) {
        ResponseEntity<Object> adminDenied = requireAdmin();
        if (adminDenied != null) return adminDenied;
        String name = request == null ? "Untitled" : String.valueOf(request.getOrDefault("name", "Untitled"));
        WorkflowDefinition definition = store.create(name);
        String user = accessGuard == null ? null : accessGuard.currentUser();
        if (definition != null && (definition.ownerId() == null || definition.ownerId().isBlank())
                && user != null && !user.isBlank()) {
            definition = withOwner(definition, user);
            definition = store.save(definition.id(), definition);
        }
        return ResponseEntity.status(201).body(definition);
    }

    @GetMapping("/workflows/{id}")
    public ResponseEntity<Object> getWorkflow(@PathVariable String id) {
        WorkflowDefinition definition = store.get(id);
        if (definition == null) {
            return ResponseEntity.status(404).body(Map.of("error", "not found"));
        }
        var denied = accessGuard == null ? null : accessGuard.requireWorkflowAccess(definition.ownerId());
        if (denied != null) return fromJaxRs(denied);
        return ResponseEntity.ok(definition);
    }

    @GetMapping("/workflows/{id}/document")
    public ResponseEntity<Object> getWorkflowDocument(@PathVariable String id) {
        WorkflowDefinition definition = store.get(id);
        if (definition == null) {
            return ResponseEntity.status(404).body(Map.of("error", "not found"));
        }
        var denied = accessGuard == null ? null : accessGuard.requireWorkflowAccess(definition.ownerId());
        if (denied != null) return fromJaxRs(denied);
        return ResponseEntity.ok(WorkflowDocuments.create(definition));
    }

    @PostMapping("/workflows/import-document")
    public ResponseEntity<Object> importWorkflowDocument(@RequestBody(required = false) WorkflowDocument document) {
        ResponseEntity<Object> adminDenied = requireAdmin();
        if (adminDenied != null) return adminDenied;
        List<String> errors = WorkflowDocuments.validate(document, nodeTypeCatalogService.current());
        if (!errors.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("valid", false, "errors", errors));
        }
        WorkflowDefinition definition = document.workflow();
        WorkflowDefinition existing = store.get(definition.id());
        if (existing != null) {
            var denied = accessGuard == null ? null : accessGuard.requireWorkflowAccess(existing.ownerId());
            if (denied != null) return fromJaxRs(denied);
        }
        definition = withOwner(definition, resolveOwner(existing, definition.ownerId()));
        WorkflowDefinition saved = store.save(definition.id(), definition);
        return ResponseEntity.status(existing == null ? 201 : 200)
                .body(WorkflowDocuments.create(saved));
    }

    @PutMapping("/workflows/{id}")
    public ResponseEntity<Object> saveWorkflow(@PathVariable String id,
            @RequestBody(required = false) WorkflowDefinition definition) {
        ResponseEntity<Object> adminDenied = requireAdmin();
        if (adminDenied != null) return adminDenied;
        WorkflowDefinition existing = store.get(id);
        if (existing != null) {
            var denied = accessGuard == null ? null : accessGuard.requireWorkflowAccess(existing.ownerId());
            if (denied != null) return fromJaxRs(denied);
        }
        var templateCheck = GraphCompiler.validateTemplatesOnly(definition);
        if (!templateCheck.valid()) {
            return ResponseEntity.badRequest().body(Map.of("valid", false, "errors", templateCheck.errors()));
        }
        if (definition != null && definition.nodes() != null && agentStore != null) {
            Set<String> knownAgentIds = new HashSet<>();
            for (WorkflowDefinition.Agent agent : definition.agents()) {
                knownAgentIds.add(agent.id());
            }
            for (String id2 : agentStore.list()) knownAgentIds.add(id2);
            List<String> missingRefs = new ArrayList<>();
            for (WorkflowDefinition.Node node : definition.nodes()) {
                if (node.data() != null && node.data().agentRef() != null && !node.data().agentRef().isBlank()) {
                    String ref = node.data().agentRef();
                    if (!knownAgentIds.contains(ref)) {
                        WorkflowDefinition.Agent inline = definition.agents().stream()
                                .filter(agent -> agent.id().equals(ref)).findFirst().orElse(null);
                        if (inline != null) {
                            try {
                                agentStore.save(ref, inline);
                            } catch (IllegalArgumentException e) {
                                return ResponseEntity.badRequest().body(Map.of("valid", false,
                                        "errors", List.of("invalid inline agent id: " + ref)));
                            }
                            knownAgentIds.add(ref);
                        } else {
                            missingRefs.add(ref);
                        }
                    }
                }
            }
            if (!missingRefs.isEmpty()) {
                java.util.logging.Logger.getLogger("WorkflowController")
                        .warning("Workflow references unknown agents: " + missingRefs);
            }
        }
        definition = withOwner(definition, resolveOwner(existing, definition.ownerId()));
        WorkflowDefinition saved = store.save(id, definition);
        return ResponseEntity.ok(saved);
    }

    @DeleteMapping("/workflows/{id}")
    public ResponseEntity<Object> deleteWorkflow(@PathVariable String id) {
        ResponseEntity<Object> adminDenied = requireAdmin();
        if (adminDenied != null) return adminDenied;
        WorkflowDefinition existing = store.get(id);
        if (existing != null) {
            var denied = accessGuard == null ? null : accessGuard.requireWorkflowAccess(existing.ownerId());
            if (denied != null) return fromJaxRs(denied);
        }
        return ResponseEntity.ok(Map.of("deleted", store.delete(id)));
    }

    @PostMapping("/workflows/validate")
    public ResponseEntity<Object> validate(@RequestBody(required = false) WorkflowDefinition definition) {
        var catalog = nodeTypeCatalogService.current();
        var result = GraphCompiler.validateForExecution(definition, knownAgentIds(), catalog);
        List<String> semanticFindings = GraphSemanticsValidator.validate(definition, catalog.registry());
        List<String> semanticErrors = new ArrayList<>();
        List<String> semanticWarnings = new ArrayList<>();
        for (String finding : semanticFindings) {
            if (finding.startsWith("WARN:")) {
                semanticWarnings.add(finding.substring(5).trim());
            } else {
                semanticErrors.add(finding);
            }
        }
        boolean valid = result.valid() && semanticErrors.isEmpty();
        List<String> allErrors = new ArrayList<>(result.errors());
        allErrors.addAll(semanticErrors);
        String summary = valid ? definition.name() + " (" + definition.nodes().size() + " nodes, semantics ok)" : null;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("valid", valid);
        body.put("errors", allErrors);
        body.put("warnings", semanticWarnings);
        body.put("summary", summary == null ? "" : summary);
        return ResponseEntity.ok(body);
    }

    @PostMapping("/workflows/generate")
    public ResponseEntity<Object> generate(@RequestBody(required = false) Map<String, Object> request) {
        ResponseEntity<Object> adminDenied = requireAdmin();
        if (adminDenied != null) return adminDenied;
        String prompt = request == null ? null : String.valueOf(request.get("prompt"));
        if (prompt == null || prompt.isBlank() || "null".equals(prompt)) {
            return ResponseEntity.badRequest().body(Map.of("error", "prompt required"));
        }
        if (!de.augmentia.qoc.workflowrunner.generate.GenerateConfig.enabled()) {
            return ResponseEntity.status(403).body(Map.of("error",
                    "workflow generation disabled (ENGINE_WORKFLOW_GENERATE_ENABLED)"));
        }
        if (de.augmentia.qoc.workflowrunner.generate.GenerateConfig.viaWorkflow()) {
            return generateViaWorkflow(prompt.trim());
        }
        try {
            java.util.function.Function<String, String> llmCaller = engine::generateText;
            de.augmentia.qoc.workflowrunner.generate.WorkflowGenerator generator =
                    new de.augmentia.qoc.workflowrunner.generate.WorkflowGenerator(
                            llmCaller, store, agentStore, new ObjectMapper());
            WorkflowDefinition definition = generator.generate(prompt.trim());
            return ResponseEntity.status(201).body(definition);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(422).body(Map.of("error", e.getMessage()));
        } catch (RuntimeException e) {
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    private ResponseEntity<Object> generateViaWorkflow(String prompt) {
        WorkflowDefinition authoring = store.get("sub_workflow_authoring");
        if (authoring == null) {
            return ResponseEntity.status(503).body(Map.of(
                    "error", "sub_workflow_authoring is not available"));
        }
        var validation = GraphCompiler.validateForExecution(authoring, knownAgentIds(),
                nodeTypeCatalogService.current());
        if (!validation.valid()) {
            return ResponseEntity.status(500).body(Map.of(
                    "error", "sub_workflow_authoring is invalid: " + validation.errors()));
        }
        String workflowId = "wf-" + java.util.UUID.randomUUID().toString().substring(0, 8);
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("prompt", prompt);
        input.put("workflow_id", workflowId);
        input.put("persist", true);
        String inputJson;
        try {
            inputJson = WorkflowJson.mapper().writeValueAsString(input);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of(
                    "error", "cannot encode authoring input: " + e.getMessage()));
        }
        String principalUser = accessGuard == null ? null : accessGuard.currentUser();
        WorkflowExecution execution;
        try {
            execution = principalUser == null || principalUser.isBlank()
                    ? executor().executeRun(authoring, inputJson)
                    : executeTransient(authoring, inputJson, principalUser);
        } catch (RuntimeException e) {
            return ResponseEntity.status(500).body(Map.of(
                    "error", "workflow authoring failed: " + e.getMessage()));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("runId", execution.runId());
        body.put("sessionId", execution.sessionId());
        body.put("finish", execution.finish());
        body.put("failed", execution.failed());
        body.put("paused", execution.paused());
        if (execution.error() != null) body.put("error", execution.error());
        if (execution.failed()) return ResponseEntity.status(422).body(body);
        if (execution.paused()) return ResponseEntity.status(202).body(body);
        WorkflowDefinition generated = store.get(workflowId);
        if (generated == null) {
            body.put("error", "authoring workflow did not persist a definition");
            return ResponseEntity.status(422).body(body);
        }
        return ResponseEntity.status(201).body(generated);
    }

    @GetMapping("/workflows/{id}/versions")
    public ResponseEntity<Object> versions(@PathVariable String id) {
        WorkflowDefinition current = store.get(id);
        if (current == null) return ResponseEntity.status(404).body(Map.of("error", "not found"));
        var denied = accessGuard == null ? null : accessGuard.requireWorkflowAccess(current.ownerId());
        if (denied != null) return fromJaxRs(denied);
        return ResponseEntity.ok(Map.of("versions", store.versions(id)));
    }

    @GetMapping("/workflows/{id}/versions/{version}")
    public ResponseEntity<Object> version(@PathVariable String id, @PathVariable String version) {
        WorkflowDefinition current = store.get(id);
        if (current == null) return ResponseEntity.status(404).body(Map.of("error", "not found"));
        var denied = accessGuard == null ? null : accessGuard.requireWorkflowAccess(current.ownerId());
        if (denied != null) return fromJaxRs(denied);
        WorkflowDefinition definition = store.version(id, version);
        if (definition == null) return ResponseEntity.status(404).body(Map.of("error", "not found"));
        return ResponseEntity.ok(definition);
    }

    @PostMapping("/workflows/run")
    public ResponseEntity<Object> run(@RequestBody(required = false) Map<String, Object> request,
            @RequestHeader(name = "X-QOC-User", required = false) String user) {
        ResponseEntity<Object> adminDenied = requireAdmin();
        if (adminDenied != null) return adminDenied;
        try {
            Object rawWorkflow = request == null ? null : request.get("workflow");
            if (rawWorkflow == null) {
                return ResponseEntity.badRequest().body(Map.of("valid", false,
                        "errors", List.of("workflow is required")));
            }
            WorkflowDefinition definition = MAPPER.convertValue(rawWorkflow, WorkflowDefinition.class);
            String input = inputJson(request.getOrDefault("input", ""));
            List<String> validationErrors = validationErrors(definition);
            if (!validationErrors.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("valid", false, "errors", validationErrors));
            }
            if (definition.id() != null && !definition.id().isBlank()) {
                WorkflowDefinition existing = store.get(definition.id());
                if (existing != null) {
                    var deniedExisting = accessGuard == null ? null
                            : accessGuard.requireWorkflowAccess(existing.ownerId());
                    if (deniedExisting != null) return fromJaxRs(deniedExisting);
                }
            }
            String principalUser = accessGuard == null ? null : accessGuard.resolveUser(user);
            WorkflowExecution execution = executeTransient(definition, input, principalUser);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("result", execution.result());
            body.put("valid", true);
            body.putAll(executionFields(execution));
            return ResponseEntity.ok(body);
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(Map.of("error", String.valueOf(e.getMessage())));
        }
    }

    @PostMapping("/workflows/{id}/run")
    public ResponseEntity<Object> runById(@PathVariable String id,
            @RequestBody(required = false) Map<String, Object> request,
            @RequestHeader(name = "X-QOC-User", required = false) String user) {
        ResponseEntity<Object> adminDenied = requireAdmin();
        if (adminDenied != null) return adminDenied;
        WorkflowDefinition definition = store.get(id);
        if (definition == null) return ResponseEntity.status(404).body(Map.of("error", "not found"));
        var denied = accessGuard == null ? null : accessGuard.requireWorkflowAccess(definition.ownerId());
        if (denied != null) return fromJaxRs(denied);
        try {
            String input = inputJson(request == null ? "" : request.getOrDefault("input", ""));
            List<String> validationErrors = validationErrors(definition);
            if (!validationErrors.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("valid", false, "errors", validationErrors));
            }
            if (definition.id() != null && !definition.id().isBlank()) {
                WorkflowDefinition existing = store.get(definition.id());
                if (existing != null) {
                    var deniedExisting = accessGuard == null ? null
                            : accessGuard.requireWorkflowAccess(existing.ownerId());
                    if (deniedExisting != null) return fromJaxRs(deniedExisting);
                }
            }
            String principalUser = accessGuard == null ? null : accessGuard.resolveUser(user);
            WorkflowExecution execution = executeTransient(definition, input, principalUser);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("result", execution.result());
            body.put("valid", true);
            body.putAll(executionFields(execution));
            return ResponseEntity.ok(body);
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(Map.of("error", String.valueOf(e.getMessage())));
        }
    }

    private static String inputJson(Object rawInput) {
        if (rawInput instanceof String text) return text;
        try {
            return WorkflowJson.mapper().writeValueAsString(rawInput);
        } catch (Exception e) {
            return String.valueOf(rawInput);
        }
    }

    @GetMapping("/workflows/runs")
    public ResponseEntity<Object> listRuns(@RequestParam(defaultValue = "50") int limit) {
        return ResponseEntity.ok(Map.of("runs", visibleRuns(limit)));
    }

    private List<WorkflowRunSnapshot> visibleRuns(int limit) {
        WorkflowRunJournal journal = new WorkflowRunJournal(engine.qocEngine());
        List<WorkflowRunSnapshot> runs = journal.scan(Math.max(1, Math.min(limit, 500)));
        String user = accessGuard == null ? null : accessGuard.currentUser();
        boolean admin = accessGuard != null && accessGuard.isAdmin();
        if (!admin && user != null && !user.isBlank()) {
            List<WorkflowRunSnapshot> filtered = new ArrayList<>();
            for (WorkflowRunSnapshot snapshot : runs) {
                try {
                    var info = engine.qocEngine().session(SessionId.parse(snapshot.runId()));
                    if (info.isPresent() && accessGuard.isOwner(info.orElseThrow(), user)) {
                        filtered.add(snapshot);
                    }
                } catch (IllegalArgumentException ignored) {
                    // invalid id: skip
                }
            }
            runs = filtered;
        }
        return runs;
    }

    @GetMapping("/workflows/runs/{runId}")
    public ResponseEntity<Object> runStatus(@PathVariable String runId) {
        if (accessGuard != null) {
            var denied = accessGuard.requireAccess(runId);
            if (denied != null) return fromJaxRs(denied);
        }
        WorkflowRunJournal journal = new WorkflowRunJournal(engine.qocEngine());
        Optional<WorkflowRunSnapshot> snapshot = journal.load(runId);
        if (snapshot.isEmpty()) return ResponseEntity.status(404).body(Map.of("error", "run not found"));
        return ResponseEntity.ok(snapshot.get());
    }

    @PostMapping("/workflows/runs/{runId}/resume")
    public ResponseEntity<Object> resumeRun(@PathVariable String runId,
            @RequestBody(required = false) Map<String, Object> request) {
        if (accessGuard != null) {
            var denied = accessGuard.requireAccess(runId);
            if (denied != null) return fromJaxRs(denied);
        }
        try {
            String decision = request == null || request.get("decision") == null
                    ? null : String.valueOf(request.get("decision"));
            String feedback = request == null || request.get("feedback") == null
                    ? null : String.valueOf(request.get("feedback"));
            WorkflowExecution execution = executor().resume(runId, decision, feedback);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("result", execution.result());
            body.put("valid", true);
            body.putAll(executionFields(execution));
            return ResponseEntity.ok(body);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(404).body(Map.of("error", String.valueOf(e.getMessage())));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(409).body(Map.of("error", String.valueOf(e.getMessage())));
        }
    }

    @PostMapping("/workflows/runs/{runId}/terminate")
    public ResponseEntity<Object> terminateRun(@PathVariable String runId) {
        if (accessGuard != null) {
            var denied = accessGuard.requireAccess(runId);
            if (denied != null) return fromJaxRs(denied);
        }
        SessionId session;
        try {
            session = SessionId.parse(runId);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(404).body(Map.of("error", "invalid run id"));
        }
        WorkflowRunJournal journal = new WorkflowRunJournal(engine.qocEngine());
        Optional<WorkflowRunSnapshot> loaded = journal.load(session);
        if (loaded.isEmpty()) return ResponseEntity.status(404).body(Map.of("error", "run not found"));
        if ("COMPLETED".equalsIgnoreCase(loaded.get().status())) {
            return ResponseEntity.status(409).body(Map.of("error", "run already completed"));
        }

        WorkflowRunControl control = WorkflowRunControl.shared();
        Set<String> affected = new LinkedHashSet<>(control.terminateTree(runId));
        List<WorkflowRunSnapshot> all = journal.scan(500);
        Map<String, WorkflowRunSnapshot> byId = new LinkedHashMap<>();
        for (WorkflowRunSnapshot run : all) byId.put(run.runId(), run);
        ArrayDeque<String> queue = new ArrayDeque<>();
        queue.add(runId);
        while (!queue.isEmpty()) {
            String parent = queue.poll();
            for (WorkflowRunSnapshot run : all) {
                if (parent.equals(run.parentRunId()) && affected.add(run.runId())) {
                    queue.add(run.runId());
                }
            }
        }
        for (String id : affected) {
            WorkflowRunSnapshot snapshot = byId.get(id);
            if (snapshot != null && ("COMPLETED".equalsIgnoreCase(snapshot.status())
                    || "CANCELLED".equalsIgnoreCase(snapshot.status()))) {
                continue;
            }
            control.terminate(id);
            SessionId affectedSession;
            try {
                affectedSession = SessionId.parse(id);
            } catch (IllegalArgumentException e) {
                continue;
            }
            try {
                engine.interrupt(affectedSession);
            } catch (RuntimeException ignored) {
                // best effort
            }
            try {
                if (questionSource != null) questionSource.cancel(affectedSession);
            } catch (RuntimeException ignored) {
                // best effort
            }
            try {
                if (approvalSource != null) approvalSource.cancel(affectedSession);
            } catch (RuntimeException ignored) {
                // best effort
            }
            try {
                if (snapshot == null || !"TERMINATED".equalsIgnoreCase(snapshot.status())) {
                    new JournalWorkflowEventSink(engine.qocEngine().stores().journal(),
                            affectedSession, id, engine.qocEngine().clock())
                            .runFinished("TERMINATED");
                }
            } catch (RuntimeException ignored) {
                // the live executor writes the same terminal event
            }
        }
        return ResponseEntity.ok(Map.of("terminated", true, "affected", new ArrayList<>(affected)));
    }

    @GetMapping("/hitl/tasks")
    public ResponseEntity<Object> listHitlTasks(@RequestParam(defaultValue = "100") int limit,
            @RequestParam(required = false) String assignee) {
        List<Map<String, Object>> tasks = new ArrayList<>();
        for (WorkflowRunSnapshot run : visibleRuns(limit)) {
            if (!"PAUSED".equalsIgnoreCase(run.status())) continue;
            String nodeId = hitlNodeId(run);
            if (nodeId.isBlank()) continue;
            Map<String, Object> task = hitlTask(run);
            Object taskAssignee = task.get("assignee");
            if (assignee != null && !assignee.isBlank()
                    && !assignee.equalsIgnoreCase(String.valueOf(taskAssignee))) {
                continue;
            }
            tasks.add(task);
        }
        return ResponseEntity.ok(Map.of("tasks", tasks));
    }

    @GetMapping("/hitl/tasks/{runId}")
    public ResponseEntity<Object> getHitlTask(@PathVariable String runId) {
        if (accessGuard != null) {
            var denied = accessGuard.requireAccess(runId);
            if (denied != null) return fromJaxRs(denied);
        }
        WorkflowRunJournal journal = new WorkflowRunJournal(engine.qocEngine());
        Optional<WorkflowRunSnapshot> loaded = journal.load(runId);
        if (loaded.isEmpty()) return ResponseEntity.status(404).body(Map.of("error", "run not found"));
        WorkflowRunSnapshot run = loaded.get();
        if (!"PAUSED".equalsIgnoreCase(run.status())) {
            return ResponseEntity.status(409).body(Map.of("error", "run is not paused"));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("task", hitlTask(run));
        body.put("run", run);
        return ResponseEntity.ok(body);
    }

    @PostMapping("/hitl/tasks/{runId}/decision")
    public ResponseEntity<Object> decideHitlTask(@PathVariable String runId,
            @RequestBody(required = false) Map<String, Object> request) {
        if (accessGuard != null) {
            var denied = accessGuard.requireAccess(runId);
            if (denied != null) return fromJaxRs(denied);
        }
        String decision = request == null || request.get("decision") == null
                ? null : String.valueOf(request.get("decision"));
        String normalized = decision == null ? "" : decision.trim().toLowerCase(java.util.Locale.ROOT);
        if (normalized.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "decision is required"));
        }
        if (!Set.of("approve", "approved", "rework", "reject", "rejected", "stop", "deny", "denied",
                "continue", "next", "resume", "ack", "acknowledge").contains(normalized)) {
            return ResponseEntity.badRequest().body(Map.of("error", "unsupported decision: " + decision));
        }
        WorkflowRunJournal journal = new WorkflowRunJournal(engine.qocEngine());
        Optional<WorkflowRunSnapshot> loaded = journal.load(runId);
        if (loaded.isEmpty()) return ResponseEntity.status(404).body(Map.of("error", "run not found"));
        if (!"PAUSED".equalsIgnoreCase(loaded.get().status())) {
            return ResponseEntity.status(409).body(Map.of("error", "run is not paused"));
        }
        String assignee = String.valueOf(hitlTask(loaded.get()).getOrDefault("assignee", "human"));
        if (accessGuard != null && !HitlAssignee.allowed(
                assignee, accessGuard.currentUser(), accessGuard.currentRoles())) {
            return ResponseEntity.status(403).body(Map.of(
                    "error", "HITL task is assigned to another user"));
        }
        String feedback = request.get("feedback") == null ? null : String.valueOf(request.get("feedback"));
        try {
            WorkflowExecution execution = executor().resume(runId, normalized, feedback);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("result", execution.result());
            body.put("valid", true);
            body.put("taskId", runId);
            body.putAll(executionFields(execution));
            return ResponseEntity.ok(body);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", String.valueOf(e.getMessage())));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(409).body(Map.of("error", String.valueOf(e.getMessage())));
        }
    }

    private Map<String, Object> hitlTask(WorkflowRunSnapshot run) {
        String nodeId = hitlNodeId(run);
        WorkflowDefinition definition = store.version(run.workflowId(), run.definitionVersion());
        if (definition == null) definition = store.findByHash(run.workflowId(), run.contentHash());
        if (definition == null) definition = store.get(run.workflowId());
        WorkflowDefinition.Node node = findNode(definition, nodeId);
        String title = node != null && node.data() != null && !node.data().title().isBlank()
                ? node.data().title() : nodeId;
        String assignee = node != null && node.data() != null ? node.data().assignee() : "human";

        Map<String, Object> task = new LinkedHashMap<>();
        task.put("taskId", run.runId());
        task.put("runId", run.runId());
        task.put("sessionId", run.sessionId());
        task.put("workflowId", run.workflowId());
        task.put("workflowName", run.workflowName());
        task.put("status", run.status());
        task.put("nodeId", nodeId);
        task.put("title", title);
        task.put("assignee", assignee);
        task.put("input", run.input());
        task.put("startedAt", run.startedAt());
        task.put("updatedAt", run.updatedAt());
        task.put("resumeCount", run.resumeCount());
        Object pending = run.nodeOutputs().get(nodeId);
        if (pending != null) task.put("pending", pending);
        return task;
    }

    private static String hitlNodeId(WorkflowRunSnapshot run) {
        if (run.pausedNodeId() != null && !run.pausedNodeId().isBlank()) return run.pausedNodeId();
        if (run.currentNodeId() != null && !run.currentNodeId().isBlank()) return run.currentNodeId();
        List<String> completed = run.completedNodes();
        return completed.isEmpty() ? "" : completed.get(completed.size() - 1);
    }

    private static WorkflowDefinition.Node findNode(WorkflowDefinition definition, String nodeId) {
        if (definition == null || nodeId == null || nodeId.isBlank()) return null;
        for (WorkflowDefinition.Node node : definition.nodes()) {
            if (nodeId.equals(node.id())) return node;
        }
        return null;
    }

    private List<String> validationErrors(WorkflowDefinition definition) {
        var catalog = nodeTypeCatalogService.current();
        var validation = GraphCompiler.validateForExecution(definition, knownAgentIds(), catalog);
        List<String> errors = new ArrayList<>(validation.errors());
        for (String finding : GraphSemanticsValidator.validate(definition, catalog.registry())) {
            if (!finding.startsWith("WARN:")) errors.add(finding);
        }
        return errors;
    }

    private WorkflowExecutor executor() {
        return new WorkflowExecutor(engine.qocEngine(), store, engine.mcp().manager(), agentStore,
                engine.qocEngine().workflowNodeMaxRepetitions(), contextDefaultTask,
                null, null, nodeTypeCatalogService.current(), contributors());
    }

    private List<NodeContributor> contributors() {
        List<NodeContributor> out = new ArrayList<>();
        nodeContributors.orderedStream().forEach(out::add);
        return List.copyOf(out);
    }

    private Set<String> knownAgentIds() {
        return new HashSet<>(agentStore.list());
    }

    private static Map<String, Object> executionFields(WorkflowExecution execution) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("runId", execution.runId());
        fields.put("sessionId", execution.sessionId());
        fields.put("finish", execution.finish());
        fields.put("failed", execution.failed());
        fields.put("paused", execution.paused());
        if (execution.error() != null) fields.put("error", execution.error());
        return fields;
    }

    private static ResponseEntity<Object> fromJaxRs(jakarta.ws.rs.core.Response response) {
        return ResponseEntity.status(response.getStatus()).body(response.getEntity());
    }
}
