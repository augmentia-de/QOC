package de.augmentia.oc.engine.http;

import com.fasterxml.jackson.databind.ObjectMapper;

import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.runner.JournalWorkflowEventSink;
import de.augmentia.qoc.workflowrunner.runner.WorkflowExecution;
import de.augmentia.qoc.workflowrunner.runner.WorkflowExecutor;
import de.augmentia.qoc.workflowrunner.runner.WorkflowRunControl;
import de.augmentia.qoc.workflowrunner.runner.WorkflowRunJournal;
import de.augmentia.qoc.workflowrunner.runner.WorkflowRunSnapshot;
import de.augmentia.qoc.workflowrunner.store.WorkflowDefinitionStore;
import de.augmentia.qoc.workflowrunner.validation.GraphCompiler;
import de.augmentia.qoc.workflowrunner.validation.GraphSemanticsValidator;

import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Path("/api")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
// Authorization is enforced manually via SessionAccessGuard (see AgentResource pattern).
public class WorkflowResource {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Inject
    Engine engine;

    /** Host node contributors (for example the optional team nodes). */
    @Inject
    Instance<NodeContributor> nodeContributors;

    @Inject
    WorkflowDefinitionStore store;

    @Inject
    de.augmentia.qoc.workflowrunner.store.AgentStorePort agentStore;

    @Inject
    SessionAccessGuard accessGuard;

    @ConfigProperty(name = "engine.workflow.authoring.admin-only", defaultValue = "true")
    boolean adminOnlyAuthoring;

    private Response requireAdmin() {
        if (adminOnlyAuthoring && accessGuard != null && !accessGuard.isAdmin()) {
            return Response.status(Response.Status.FORBIDDEN)
                    .entity(Map.of("_tag", "Forbidden", "message", "admin role required"))
                    .build();
        }
        return null;
    }

    /**
     * Runs a definition transiently with the authenticated principal (roles and
     * claims included). The string-only overload loses roles, which breaks
     * policy-aware nodes such as {@code team_apply}.
     */
    private WorkflowExecution executeTransient(WorkflowDefinition def, String input, String user) {
        if (accessGuard != null) {
            de.augmentia.oc.engine.core.model.Principal principal = accessGuard.currentPrincipal();
            if (principal != null && principal.id() != null && !principal.id().isBlank()
                    && !"anonymous".equals(principal.id())) {
                return executor().executeRun(def, input, principal, null, "", "", false);
            }
        }
        return executor().executeRunTransient(def, input, user);
    }

    /**
     * Non-admins can create workflows but cannot transfer an existing
     * workflow to another owner. Admins may set an explicit owner.
     */
    private String resolveOwner(WorkflowDefinition existing, String requested) {
        String user = accessGuard == null ? null : accessGuard.currentUser();
        boolean admin = accessGuard != null && accessGuard.isAdmin();
        if (existing == null) {
            if (admin && requested != null && !requested.isBlank()) return requested;
            return user == null ? "" : user;
        }
        if (admin && requested != null && !requested.isBlank()
                && !requested.equals(existing.ownerId())) {
            return requested;
        }
        return existing.ownerId() == null ? "" : existing.ownerId();
    }

    private static WorkflowDefinition withOwner(WorkflowDefinition def, String owner) {
        return new WorkflowDefinition(def.id(), def.name(), def.version(), def.status(),
                def.nodes(), def.edges(), def.agents(), owner == null ? "" : owner,
                def.systemPrompt(), def.inputSchema());
    }

    @Inject
    NodeTypeCatalogService nodeTypeCatalogService;

    @Inject
    DurableQuestionSource questionSource;

    @Inject
    DurableApprovalSource approvalSource;

    @Inject
    @ConfigProperty(name = "engine.context.default-task", defaultValue = "start")
    String contextDefaultTask;

    @GET
    @Path("/workflows")
    public Response listWorkflows() {
        String user = accessGuard == null ? null : accessGuard.currentUser();
        boolean admin = accessGuard != null && accessGuard.isAdmin();
        return Response.ok(Map.of("workflows", store.listVisible(user, admin))).build();
    }

    @POST
    @Path("/workflows")
    public Response createWorkflow(Map<String, Object> request) {
        Response adminDenied = requireAdmin();
        if (adminDenied != null) return adminDenied;
        String name = request == null ? "Untitled" : String.valueOf(request.getOrDefault("name", "Untitled"));
        WorkflowDefinition def = store.create(name);
        String user = accessGuard == null ? null : accessGuard.currentUser();
        if (def != null && (def.ownerId() == null || def.ownerId().isBlank()) && user != null && !user.isBlank()) {
            def = new WorkflowDefinition(def.id(), def.name(), def.version(), def.status(),
                    def.nodes(), def.edges(), def.agents(), user, def.systemPrompt(), def.inputSchema());
            def = store.save(def.id(), def);
        }
        return Response.status(Response.Status.CREATED).entity(def).build();
    }

    @GET
    @Path("/workflows/{id}")
    public Response getWorkflow(@PathParam("id") String id) {
        WorkflowDefinition def = store.get(id);
        if (def == null) return Response.status(Response.Status.NOT_FOUND).entity(Map.of("error", "not found")).build();
        Response denied = accessGuard == null ? null : accessGuard.requireWorkflowAccess(def.ownerId());
        if (denied != null) return denied;
        return Response.ok(def).build();
    }

    @GET
    @Path("/workflows/{id}/document")
    public Response getWorkflowDocument(@PathParam("id") String id) {
        WorkflowDefinition def = store.get(id);
        if (def == null) {
            return Response.status(Response.Status.NOT_FOUND)
                    .entity(Map.of("error", "not found")).build();
        }
        Response denied = accessGuard == null ? null : accessGuard.requireWorkflowAccess(def.ownerId());
        if (denied != null) return denied;
        return Response.ok(de.augmentia.qoc.workflowrunner.store.WorkflowDocuments.create(def)).build();
    }

    @POST
    @Path("/workflows/import-document")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response importWorkflowDocument(
            de.augmentia.qoc.workflowrunner.model.WorkflowDocument document) {
        Response adminDenied = requireAdmin();
        if (adminDenied != null) return adminDenied;
        java.util.List<String> errors =
                de.augmentia.qoc.workflowrunner.store.WorkflowDocuments.validate(document, nodeTypeCatalogService.current());
        if (!errors.isEmpty()) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(Map.of("valid", false, "errors", errors)).build();
        }
        WorkflowDefinition def = document.workflow();
        WorkflowDefinition existing = store.get(def.id());
        if (existing != null) {
            Response denied = accessGuard == null ? null : accessGuard.requireWorkflowAccess(existing.ownerId());
            if (denied != null) return denied;
        }
        def = withOwner(def, resolveOwner(existing, def.ownerId()));
        WorkflowDefinition saved = store.save(def.id(), def);
        return Response.status(existing == null ? Response.Status.CREATED : Response.Status.OK)
                .entity(de.augmentia.qoc.workflowrunner.store.WorkflowDocuments.create(saved))
                .build();
    }

    @PUT
    @Path("/workflows/{id}")
    public Response saveWorkflow(@PathParam("id") String id, WorkflowDefinition def) {
        Response adminDenied = requireAdmin();
        if (adminDenied != null) return adminDenied;
        WorkflowDefinition existing = store.get(id);
        if (existing != null) {
            Response denied = accessGuard == null ? null : accessGuard.requireWorkflowAccess(existing.ownerId());
            if (denied != null) return denied;
        }
        // Platzhalter praeventiv pruefen: unaufgeloeste Templates wuerden sonst
        // erst beim Lauf auffallen. Bewusst nur Templates — ein Entwurf ohne
        // end node or with open agent refs must remain storable.
        var templateCheck = GraphCompiler.validateTemplatesOnly(def);
        if (!templateCheck.valid()) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(Map.of("valid", false, "errors", templateCheck.errors())).build();
        }
        // Agent-Store Synchronisation (P0): pruefe ob alle agentRefs im Agent-Store
        // existieren. Fehlende Agents werden aus der inline agents[]-Liste
        // auto-registriert; nicht aufloesbare Refs erzeugen eine Warnung.
        if (def != null && def.nodes() != null && agentStore != null) {
            java.util.Set<String> knownAgentIds = new java.util.HashSet<>();
            for (de.augmentia.qoc.workflowrunner.model.WorkflowDefinition.Agent a : def.agents()) {
                knownAgentIds.add(a.id());
            }
            for (String aid : agentStore.list()) knownAgentIds.add(aid);
            java.util.List<String> missingRefs = new java.util.ArrayList<>();
            for (WorkflowDefinition.Node n : def.nodes()) {
                if (n.data() != null && n.data().agentRef() != null && !n.data().agentRef().isBlank()) {
                    String ref = n.data().agentRef();
                    if (!knownAgentIds.contains(ref)) {
                        // Auto-register from inline agents if available
                        de.augmentia.qoc.workflowrunner.model.WorkflowDefinition.Agent inline =
                                def.agents().stream().filter(a -> a.id().equals(ref)).findFirst().orElse(null);
                        if (inline != null) {
                            try {
                                agentStore.save(ref, inline);
                            } catch (IllegalArgumentException e) {
                                return Response.status(Response.Status.BAD_REQUEST)
                                        .entity(Map.of("valid", false,
                                                "errors", List.of("invalid inline agent id: " + ref))).build();
                            }
                            knownAgentIds.add(ref);
                        } else {
                            missingRefs.add(ref);
                        }
                    }
                }
            }
            if (!missingRefs.isEmpty()) {
                java.util.logging.Logger.getLogger("WorkflowResource").warning("Workflow references unknown agents: " + missingRefs);
            }
        }

        // Keep the existing owner on updates; only admins may transfer it.
        def = withOwner(def, resolveOwner(existing, def.ownerId()));
        WorkflowDefinition saved = store.save(id, def);
        return Response.ok(saved).build();
    }

    @DELETE
    @Path("/workflows/{id}")
    public Response deleteWorkflow(@PathParam("id") String id) {
        Response adminDenied = requireAdmin();
        if (adminDenied != null) return adminDenied;
        WorkflowDefinition existing = store.get(id);
        if (existing != null) {
            Response denied = accessGuard == null ? null : accessGuard.requireWorkflowAccess(existing.ownerId());
            if (denied != null) return denied;
        }
        boolean deleted = store.delete(id);
        return Response.ok(Map.of("deleted", deleted)).build();
    }

    @POST
    @Path("/workflows/validate")
    public Response validate(WorkflowDefinition def) {
        var catalog = nodeTypeCatalogService.current();
        var result = GraphCompiler.validateForExecution(def, knownAgentIds(), catalog);
        // P7.4: Include semantic findings (reachability, dead ends, decision branches, etc.)
        java.util.List<String> semanticFindings = GraphSemanticsValidator.validate(def, catalog.registry());
        java.util.List<String> semanticErrors = new java.util.ArrayList<>();
        java.util.List<String> semanticWarnings = new java.util.ArrayList<>();
        for (String f : semanticFindings) {
            if (f.startsWith("WARN:")) {
                semanticWarnings.add(f.substring(5).trim());
            } else {
                semanticErrors.add(f);
            }
        }
        // Merge semantic errors into the overall validity
        boolean valid = result.valid() && semanticErrors.isEmpty();
        java.util.List<String> allErrors = new java.util.ArrayList<>(result.errors());
        allErrors.addAll(semanticErrors);
        String summary = valid
                ? def.name() + " (" + def.nodes().size() + " nodes, semantics ok)"
                : null;
        java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("valid", valid);
        body.put("errors", allErrors);
        body.put("warnings", semanticWarnings);
        body.put("summary", summary == null ? "" : summary);
        return Response.ok(body).build();
    }

    @POST
    @Path("/workflows/generate")
    public Response generate(Map<String, Object> request) {
        Response adminDenied = requireAdmin();
        if (adminDenied != null) return adminDenied;
        String prompt = request == null ? null : String.valueOf(request.get("prompt"));
        if (prompt == null || prompt.isBlank() || "null".equals(prompt)) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(Map.of("error", "prompt required")).build();
        }
        if (!de.augmentia.qoc.workflowrunner.generate.GenerateConfig.enabled()) {
            return Response.status(Response.Status.FORBIDDEN)
                    .entity(Map.of("error", "workflow generation disabled (ENGINE_WORKFLOW_GENERATE_ENABLED)")).build();
        }
        if (de.augmentia.qoc.workflowrunner.generate.GenerateConfig.viaWorkflow()) {
            return generateViaWorkflow(prompt.trim());
        }
        try {
            java.util.function.Function<String, String> llmCaller = p -> engine.generateText(p);
            de.augmentia.qoc.workflowrunner.generate.WorkflowGenerator generator =
                    new de.augmentia.qoc.workflowrunner.generate.WorkflowGenerator(
                            llmCaller, store, agentStore, new com.fasterxml.jackson.databind.ObjectMapper());
            WorkflowDefinition def = generator.generate(prompt.trim());
            return Response.status(Response.Status.CREATED).entity(def).build();
        } catch (IllegalArgumentException e) {
            return Response.status(422)
                    .entity(Map.of("error", e.getMessage())).build();
        } catch (Exception e) {
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(Map.of("error", e.getMessage())).build();
        }
    }

    /**
     * Runs {@code sub_workflow_authoring} through the regular workflow engine.
     * The generated definition is written by the final persist node; the ID is
     * chosen by the API so it does not depend on the engine result text.
     */
    private Response generateViaWorkflow(String prompt) {
        WorkflowDefinition authoring = store.get("sub_workflow_authoring");
        if (authoring == null) {
            return Response.status(Response.Status.SERVICE_UNAVAILABLE)
                    .entity(Map.of("error", "sub_workflow_authoring is not available")).build();
        }
        var validation = GraphCompiler.validateForExecution(authoring, knownAgentIds(),
                nodeTypeCatalogService.current());
        if (!validation.valid()) {
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(Map.of("error", "sub_workflow_authoring is invalid: " + validation.errors())).build();
        }

        String workflowId = "wf-" + java.util.UUID.randomUUID().toString().substring(0, 8);
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("prompt", prompt);
        input.put("workflow_id", workflowId);
        input.put("persist", true);
        String inputJson;
        try {
            inputJson = de.augmentia.qoc.workflowrunner.store.WorkflowJson.mapper()
                    .writeValueAsString(input);
        } catch (Exception e) {
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(Map.of("error", "cannot encode authoring input: " + e.getMessage())).build();
        }

        String principalUser = accessGuard == null ? null : accessGuard.currentUser();
        WorkflowExecution execution;
        try {
            execution = principalUser == null || principalUser.isBlank()
                    ? executor().executeRun(authoring, inputJson)
                    : executeTransient(authoring, inputJson, principalUser);
        } catch (RuntimeException e) {
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(Map.of("error", "workflow authoring failed: " + e.getMessage())).build();
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("runId", execution.runId());
        body.put("sessionId", execution.sessionId());
        body.put("finish", execution.finish());
        body.put("failed", execution.failed());
        body.put("paused", execution.paused());
        if (execution.error() != null) body.put("error", execution.error());
        if (execution.failed()) {
            return Response.status(422).entity(body).build();
        }
        if (execution.paused()) {
            return Response.status(Response.Status.ACCEPTED).entity(body).build();
        }
        WorkflowDefinition generated = store.get(workflowId);
        if (generated == null) {
            body.put("error", "authoring workflow did not persist a definition");
            return Response.status(422).entity(body).build();
        }
        return Response.status(Response.Status.CREATED).entity(generated).build();
    }

    @GET
    @Path("/workflows/{id}/versions")
    public Response versions(@PathParam("id") String id) {
        WorkflowDefinition current = store.get(id);
        if (current == null) {
            return Response.status(Response.Status.NOT_FOUND).entity(Map.of("error", "not found")).build();
        }
        Response denied = accessGuard == null ? null : accessGuard.requireWorkflowAccess(current.ownerId());
        if (denied != null) return denied;
        return Response.ok(Map.of("versions", store.versions(id))).build();
    }

    @GET
    @Path("/workflows/{id}/versions/{version}")
    public Response version(@PathParam("id") String id, @PathParam("version") String version) {
        WorkflowDefinition current = store.get(id);
        if (current == null) {
            return Response.status(Response.Status.NOT_FOUND).entity(Map.of("error", "not found")).build();
        }
        Response denied = accessGuard == null ? null : accessGuard.requireWorkflowAccess(current.ownerId());
        if (denied != null) return denied;
        WorkflowDefinition def = store.version(id, version);
        if (def == null) return Response.status(Response.Status.NOT_FOUND).entity(Map.of("error", "not found")).build();
        return Response.ok(def).build();
    }

    @POST
    @Path("/workflows/run")
    public Response run(Map<String, Object> request,
                        @HeaderParam("X-QOC-User") String user) {
        Response adminDenied = requireAdmin();
        if (adminDenied != null) return adminDenied;
        try {
            Object rawWorkflow = request == null ? null : request.get("workflow");
            if (rawWorkflow == null) {
                return Response.status(Response.Status.BAD_REQUEST)
                        .entity(Map.of("valid", false, "errors", List.of("workflow is required"))).build();
            }
            WorkflowDefinition def = MAPPER.convertValue(rawWorkflow, WorkflowDefinition.class);
            Object rawInput = request.getOrDefault("input", "");
            String input;
            if (rawInput instanceof String s) {
                input = s;
            } else {
                // Preserve structured job descriptors as JSON. Map.toString()
                // ({key=value}) is not parseable by the intake/slicer and
                // silently lost service_name/base_package/architecture_template_id.
                try {
                    input = de.augmentia.qoc.workflowrunner.store.WorkflowJson.mapper()
                            .writeValueAsString(rawInput);
                } catch (Exception e) {
                    input = String.valueOf(rawInput);
                }
            }
            java.util.List<String> validationErrors = validationErrors(def);
            if (!validationErrors.isEmpty()) {
                return Response.status(Response.Status.BAD_REQUEST)
                        .entity(Map.of("valid", false, "errors", validationErrors)).build();
            }
            if (def.id() != null && !def.id().isBlank()) {
                WorkflowDefinition existing = store.get(def.id());
                if (existing != null) {
                    Response deniedExisting = accessGuard == null ? null : accessGuard.requireWorkflowAccess(existing.ownerId());
                    if (deniedExisting != null) return deniedExisting;
                }
            }
            String principalUser = accessGuard == null ? null : accessGuard.resolveUser(user);
            WorkflowExecution execution = executeTransient(def, input, principalUser);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("result", execution.result());
            body.put("valid", true);
            body.putAll(executionFields(execution));
            return Response.ok(body).build();
        } catch (Exception e) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(Map.of("error", e.getMessage())).build();
        }
    }

    @POST
    @Path("/workflows/{id}/run")
    public Response runById(@PathParam("id") String id, Map<String, Object> request,
                            @HeaderParam("X-QOC-User") String user) {
        Response adminDenied = requireAdmin();
        if (adminDenied != null) return adminDenied;
        WorkflowDefinition def = store.get(id);
        if (def == null) return Response.status(Response.Status.NOT_FOUND)
                .entity(Map.of("error", "not found")).build();
        Response denied = accessGuard == null ? null : accessGuard.requireWorkflowAccess(def.ownerId());
        if (denied != null) return denied;
        try {
            Object rawInput = request == null ? "" : request.getOrDefault("input", "");
            String input;
            if (rawInput instanceof String s) {
                input = s;
            } else {
                // Preserve structured job descriptors as JSON. Map.toString()
                // ({key=value}) is not parseable by the intake/slicer and
                // silently lost service_name/base_package/architecture_template_id.
                try {
                    input = de.augmentia.qoc.workflowrunner.store.WorkflowJson.mapper()
                            .writeValueAsString(rawInput);
                } catch (Exception e) {
                    input = String.valueOf(rawInput);
                }
            }
            java.util.List<String> validationErrors = validationErrors(def);
            if (!validationErrors.isEmpty()) {
                return Response.status(Response.Status.BAD_REQUEST)
                        .entity(Map.of("valid", false, "errors", validationErrors)).build();
            }
            if (def.id() != null && !def.id().isBlank()) {
                WorkflowDefinition existing = store.get(def.id());
                if (existing != null) {
                    Response deniedExisting = accessGuard == null ? null : accessGuard.requireWorkflowAccess(existing.ownerId());
                    if (deniedExisting != null) return deniedExisting;
                }
            }
            String principalUser = accessGuard == null ? null : accessGuard.resolveUser(user);
            WorkflowExecution execution = executeTransient(def, input, principalUser);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("result", execution.result());
            body.put("valid", true);
            body.putAll(executionFields(execution));
            return Response.ok(body).build();
        } catch (Exception e) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(Map.of("error", e.getMessage())).build();
        }
    }

    @GET
    @Path("/workflows/runs")
    public Response listRuns(@QueryParam("limit") @DefaultValue("50") int limit) {
        return Response.ok(Map.of("runs", visibleRuns(limit))).build();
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
                    var info = engine.qocEngine().session(
                            de.augmentia.oc.engine.core.model.SessionId.parse(snapshot.runId()));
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

    @GET
    @Path("/workflows/runs/{runId}")
    public Response runStatus(@PathParam("runId") String runId) {
        if (accessGuard != null) {
            Response denied = accessGuard.requireAccess(runId);
            if (denied != null) return denied;
        }
        WorkflowRunJournal journal = new WorkflowRunJournal(engine.qocEngine());
        Optional<WorkflowRunSnapshot> snapshot = journal.load(runId);
        if (snapshot.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).entity(Map.of("error", "run not found")).build();
        }
        return Response.ok(snapshot.get()).build();
    }

    @POST
    @Path("/workflows/runs/{runId}/resume")
    @Consumes(MediaType.WILDCARD)
    public Response resumeRun(@PathParam("runId") String runId, Map<String, Object> request) {
        if (accessGuard != null) {
            Response denied = accessGuard.requireAccess(runId);
            if (denied != null) return denied;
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
            return Response.ok(body).build();
        } catch (IllegalArgumentException e) {
            return Response.status(Response.Status.NOT_FOUND)
                    .entity(Map.of("error", e.getMessage())).build();
        } catch (IllegalStateException e) {
            return Response.status(Response.Status.CONFLICT)
                    .entity(Map.of("error", e.getMessage())).build();
        }
    }

    /**
     * Terminates a run and every descendant run (sub-workflows). The operation
     * is durable: a {@code WorkflowRunFinished("TERMINATED")} event is appended
     * for every affected run, and the live thread is interrupted as a fast path
     * for blocking provider/tool calls.
     */
    @POST
    @Path("/workflows/runs/{runId}/terminate")
    @Consumes(MediaType.WILDCARD)
    public Response terminateRun(@PathParam("runId") String runId) {
        if (accessGuard != null) {
            Response denied = accessGuard.requireAccess(runId);
            if (denied != null) return denied;
        }
        SessionId session;
        try {
            session = SessionId.parse(runId);
        } catch (IllegalArgumentException e) {
            return Response.status(Response.Status.NOT_FOUND)
                    .entity(Map.of("error", "invalid run id")).build();
        }
        WorkflowRunJournal journal = new WorkflowRunJournal(engine.qocEngine());
        Optional<WorkflowRunSnapshot> loaded = journal.load(session);
        if (loaded.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND)
                    .entity(Map.of("error", "run not found")).build();
        }
        if ("COMPLETED".equalsIgnoreCase(loaded.get().status())) {
            return Response.status(Response.Status.CONFLICT)
                    .entity(Map.of("error", "run already completed")).build();
        }

        WorkflowRunControl control = WorkflowRunControl.shared();
        java.util.Set<String> affected = new java.util.LinkedHashSet<>(control.terminateTree(runId));

        // Durable descendants: a restart clears the in-memory registry, so the
        // persisted parent links are the fallback.
        List<WorkflowRunSnapshot> all = journal.scan(500);
        Map<String, WorkflowRunSnapshot> byId = new LinkedHashMap<>();
        for (WorkflowRunSnapshot run : all) byId.put(run.runId(), run);
        java.util.ArrayDeque<String> queue = new java.util.ArrayDeque<>();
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
            // Never retroactively terminate a run that already completed or
            // was cancelled; only live/paused/failed descendants are affected.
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
                // Best effort: the cooperative flag still stops the next node.
            }
            try {
                if (questionSource != null) questionSource.cancel(affectedSession);
            } catch (RuntimeException ignored) {
            }
            try {
                if (approvalSource != null) approvalSource.cancel(affectedSession);
            } catch (RuntimeException ignored) {
            }
            try {
                if (snapshot == null || !"TERMINATED".equalsIgnoreCase(snapshot.status())) {
                    new JournalWorkflowEventSink(
                            engine.qocEngine().stores().journal(),
                            affectedSession, id, engine.qocEngine().clock())
                            .runFinished("TERMINATED");
                }
            } catch (RuntimeException ignored) {
                // The live executor writes the same terminal event.
            }
        }
        return Response.ok(Map.of("terminated", true,
                "affected", new ArrayList<>(affected))).build();
    }

    /**
     * Lists durable HITL tasks. A task is a PAUSED workflow run; its identity is
     * the run ID because the run journal is the durable task store in this
     * version.
     */
    @GET
    @Path("/hitl/tasks")
    public Response listHitlTasks(@QueryParam("limit") @DefaultValue("100") int limit,
                                  @QueryParam("assignee") String assignee) {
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
        return Response.ok(Map.of("tasks", tasks)).build();
    }

    @GET
    @Path("/hitl/tasks/{runId}")
    public Response getHitlTask(@PathParam("runId") String runId) {
        if (accessGuard != null) {
            Response denied = accessGuard.requireAccess(runId);
            if (denied != null) return denied;
        }
        WorkflowRunJournal journal = new WorkflowRunJournal(engine.qocEngine());
        Optional<WorkflowRunSnapshot> loaded = journal.load(runId);
        if (loaded.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND)
                    .entity(Map.of("error", "run not found")).build();
        }
        WorkflowRunSnapshot run = loaded.get();
        if (!"PAUSED".equalsIgnoreCase(run.status())) {
            return Response.status(Response.Status.CONFLICT)
                    .entity(Map.of("error", "run is not paused")).build();
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("task", hitlTask(run));
        body.put("run", run);
        return Response.ok(body).build();
    }

    /**
     * Applies a human decision and resumes the paused workflow. The decision is
     * validated here and again by {@link WorkflowExecutor#resume(String, String, String)}.
     */
    @POST
    @Path("/hitl/tasks/{runId}/decision")
    @Consumes(MediaType.WILDCARD)
    public Response decideHitlTask(@PathParam("runId") String runId, Map<String, Object> request) {
        if (accessGuard != null) {
            Response denied = accessGuard.requireAccess(runId);
            if (denied != null) return denied;
        }
        String decision = request == null || request.get("decision") == null
                ? null : String.valueOf(request.get("decision"));
        String normalized = decision == null ? "" : decision.trim().toLowerCase(java.util.Locale.ROOT);
        if (normalized.isBlank()) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(Map.of("error", "decision is required")).build();
        }
        if (!java.util.Set.of("approve", "approved", "rework", "reject", "rejected", "stop",
                "deny", "denied", "continue", "next", "resume", "ack", "acknowledge")
                .contains(normalized)) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(Map.of("error", "unsupported decision: " + decision)).build();
        }

        WorkflowRunJournal journal = new WorkflowRunJournal(engine.qocEngine());
        Optional<WorkflowRunSnapshot> loaded = journal.load(runId);
        if (loaded.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND)
                    .entity(Map.of("error", "run not found")).build();
        }
        if (!"PAUSED".equalsIgnoreCase(loaded.get().status())) {
            return Response.status(Response.Status.CONFLICT)
                    .entity(Map.of("error", "run is not paused")).build();
        }
        String assignee = String.valueOf(hitlTask(loaded.get()).getOrDefault("assignee", "human"));
        if (accessGuard != null && !de.augmentia.qoc.workflowrunner.runner.HitlAssignee.allowed(
                assignee, accessGuard.currentUser(), accessGuard.currentRoles())) {
            return Response.status(Response.Status.FORBIDDEN)
                    .entity(Map.of("error", "HITL task is assigned to another user")).build();
        }
        String feedback = request.get("feedback") == null ? null : String.valueOf(request.get("feedback"));
        try {
            WorkflowExecution execution = executor().resume(runId, normalized, feedback);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("result", execution.result());
            body.put("valid", true);
            body.put("taskId", runId);
            body.putAll(executionFields(execution));
            return Response.ok(body).build();
        } catch (IllegalArgumentException e) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(Map.of("error", e.getMessage())).build();
        } catch (IllegalStateException e) {
            return Response.status(Response.Status.CONFLICT)
                    .entity(Map.of("error", e.getMessage())).build();
        }
    }

    private Map<String, Object> hitlTask(WorkflowRunSnapshot run) {
        String nodeId = hitlNodeId(run);
        WorkflowDefinition def = store.version(run.workflowId(), run.definitionVersion());
        if (def == null) def = store.findByHash(run.workflowId(), run.contentHash());
        if (def == null) def = store.get(run.workflowId());
        WorkflowDefinition.Node node = findNode(def, nodeId);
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
        if (run.pausedNodeId() != null && !run.pausedNodeId().isBlank()) {
            return run.pausedNodeId();
        }
        // Backward compatibility for runs journaled before pausedNodeId existed:
        // those snapshots advanced currentNodeId to the paused node.
        if (run.currentNodeId() != null && !run.currentNodeId().isBlank()) {
            return run.currentNodeId();
        }
        List<String> completed = run.completedNodes();
        return completed.isEmpty() ? "" : completed.get(completed.size() - 1);
    }

    private static WorkflowDefinition.Node findNode(WorkflowDefinition def, String nodeId) {
        if (def == null || nodeId == null || nodeId.isBlank()) return null;
        for (WorkflowDefinition.Node node : def.nodes()) {
            if (nodeId.equals(node.id())) return node;
        }
        return null;
    }

    private java.util.List<String> validationErrors(WorkflowDefinition def) {
        var catalog = nodeTypeCatalogService.current();
        var validation = GraphCompiler.validateForExecution(def, knownAgentIds(), catalog);
        java.util.List<String> errors = new java.util.ArrayList<>(validation.errors());
        for (String finding : GraphSemanticsValidator.validate(def, catalog.registry())) {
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
        if (nodeContributors == null) return List.of();
        List<NodeContributor> out = new ArrayList<>();
        for (NodeContributor contributor : nodeContributors) out.add(contributor);
        return List.copyOf(out);
    }

    /** Global agents may be referenced from workflow nodes (Option B). */
    private java.util.Set<String> knownAgentIds() {
        return new java.util.HashSet<>(agentStore.list());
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
}
