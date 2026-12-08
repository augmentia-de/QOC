package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.oc.engine.core.error.Aborted;
import de.augmentia.oc.engine.core.model.EngineResult;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.SessionError;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.runtime.QocEngine;
import de.augmentia.oc.engine.runtime.claim.ClaimLease;
import de.augmentia.oc.engine.runtime.tool.mcp.McpServerManager;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalog;
import de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalogLoader;
import de.augmentia.qoc.workflowrunner.store.WorkflowDefinitionStore;
import de.augmentia.qoc.workflowrunner.store.WorkflowJson;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Executes a ReactFlow-based workflow definition.
 * Ported from agentflow's DeclarativeAgentWorkflow, adapted for ReactFlow format (edges instead of dependsOn).
 *
 * <p>Agent names are prefixed with {@code wf:Name:Version} to avoid conflicts
 * with QOC-internal agents.</p>
 *
 * <p>Execution state lives in the engine journal. The workflow itself is
 * persisted as a specification plus an immutable snapshot of the expanded
 * graph; a retry therefore replays exactly the graph that was started.</p>
 */
public class WorkflowExecutor {

    private static final Logger LOG = LoggerFactory.getLogger(WorkflowExecutor.class);

    /** Decisions accepted by the HITL gate. */
    private static final java.util.Set<String> HITL_DECISIONS = java.util.Set.of(
            "approve", "approved", "rework", "reject", "rejected", "stop",
            "deny", "denied", "continue", "next", "resume", "ack", "acknowledge");

    private final QocEngine engine;
    private final WorkflowDefinitionStore store;
    private final McpServerManager mcpManager;
    private final de.augmentia.qoc.workflowrunner.store.AgentStorePort agentStore;
    private final int maxNodeRepetitions;
    private final String defaultContextTask;
    private final de.augmentia.qoc.workflowrunner.policy.ExecutionPolicy executionPolicy;
    private final WorkflowRunControl runControl;
    private final NodeTypeCatalog catalog;
    private final List<de.augmentia.qoc.workflowrunner.registry.NodeContributor> nodeContributors;

    public WorkflowExecutor(QocEngine engine, WorkflowDefinitionStore store) {
        this(engine, store, null, null);
    }

    public WorkflowExecutor(QocEngine engine, WorkflowDefinitionStore store, McpServerManager mcpManager) {
        this(engine, store, mcpManager, null);
    }

    public WorkflowExecutor(QocEngine engine, WorkflowDefinitionStore store,
                            McpServerManager mcpManager,
                            de.augmentia.qoc.workflowrunner.store.AgentStorePort agentStore) {
        this(engine, store, mcpManager, agentStore, 5);
    }

    public WorkflowExecutor(QocEngine engine, WorkflowDefinitionStore store,
                            McpServerManager mcpManager,
                            de.augmentia.qoc.workflowrunner.store.AgentStorePort agentStore,
                            int maxNodeRepetitions) {
        this(engine, store, mcpManager, agentStore, maxNodeRepetitions, "start");
    }

    public WorkflowExecutor(QocEngine engine, WorkflowDefinitionStore store,
                            McpServerManager mcpManager,
                            de.augmentia.qoc.workflowrunner.store.AgentStorePort agentStore,
                            int maxNodeRepetitions, String defaultContextTask) {
        this(engine, store, mcpManager, agentStore, maxNodeRepetitions, defaultContextTask, null);
    }

    /**
     * @param executionPolicy central policy for the budget/fingerprint gate; when
     *                        {@code null} the policy is resolved lazily through
     *                        {@code ExecutionPolicyLoader} (external directory →
     *                        classpath → defaults)
     */
    public WorkflowExecutor(QocEngine engine, WorkflowDefinitionStore store,
                            McpServerManager mcpManager,
                            de.augmentia.qoc.workflowrunner.store.AgentStorePort agentStore,
                            int maxNodeRepetitions, String defaultContextTask,
                            de.augmentia.qoc.workflowrunner.policy.ExecutionPolicy executionPolicy) {
        this(engine, store, mcpManager, agentStore, maxNodeRepetitions, defaultContextTask,
                executionPolicy, WorkflowRunControl.shared());
    }

    /**
     * @param runControl run registry used for cooperative termination; when
     *                   {@code null} the shared registry is used
     */
    public WorkflowExecutor(QocEngine engine, WorkflowDefinitionStore store,
                            McpServerManager mcpManager,
                            de.augmentia.qoc.workflowrunner.store.AgentStorePort agentStore,
                            int maxNodeRepetitions, String defaultContextTask,
                            de.augmentia.qoc.workflowrunner.policy.ExecutionPolicy executionPolicy,
                            WorkflowRunControl runControl) {
        this(engine, store, mcpManager, agentStore, maxNodeRepetitions, defaultContextTask,
                executionPolicy, runControl, null);
    }

    /**
     * @param catalog node catalog snapshot for this executor; {@code null}
     *                resolves the host catalog, then the configured sources.
     *                The snapshot is used for every run started by this
     *                executor, so a concurrent reload cannot change an
     *                in-flight graph.
     */
    public WorkflowExecutor(QocEngine engine, WorkflowDefinitionStore store,
                            McpServerManager mcpManager,
                            de.augmentia.qoc.workflowrunner.store.AgentStorePort agentStore,
                            int maxNodeRepetitions, String defaultContextTask,
                            de.augmentia.qoc.workflowrunner.policy.ExecutionPolicy executionPolicy,
                            WorkflowRunControl runControl, NodeTypeCatalog catalog) {
        this(engine, store, mcpManager, agentStore, maxNodeRepetitions, defaultContextTask,
                executionPolicy, runControl, catalog, List.of());
    }

    /**
     * @param nodeContributors host node contributors; passed to every dispatcher
     *                         (including nested subworkflow executors)
     */
    public WorkflowExecutor(QocEngine engine, WorkflowDefinitionStore store,
                            McpServerManager mcpManager,
                            de.augmentia.qoc.workflowrunner.store.AgentStorePort agentStore,
                            int maxNodeRepetitions, String defaultContextTask,
                            de.augmentia.qoc.workflowrunner.policy.ExecutionPolicy executionPolicy,
                            WorkflowRunControl runControl, NodeTypeCatalog catalog,
                            List<de.augmentia.qoc.workflowrunner.registry.NodeContributor> nodeContributors) {
        this.engine = engine;
        this.store = store;
        this.mcpManager = mcpManager;
        this.agentStore = agentStore;
        this.maxNodeRepetitions = Math.max(1, maxNodeRepetitions);
        this.defaultContextTask = (defaultContextTask == null || defaultContextTask.isBlank()) ? "start" : defaultContextTask;
        this.executionPolicy = executionPolicy;
        this.runControl = runControl == null ? WorkflowRunControl.shared() : runControl;
        this.catalog = (catalog == null || catalog.size() == 0) ? loadCatalog() : catalog;
        this.nodeContributors = nodeContributors == null ? List.of() : List.copyOf(nodeContributors);
    }

    private static NodeTypeCatalog loadCatalog() {
        try {
            return NodeTypeCatalogLoader.load();
        } catch (RuntimeException e) {
            LOG.warn("Node catalog not available for workflow executor: {}", e.getMessage());
            return NodeTypeCatalog.empty();
        }
    }

    /** The catalog snapshot used by this executor. */
    public NodeTypeCatalog catalog() {
        return catalog;
    }

    /** The policy in effect; resolved on first use when none was injected. */
    private de.augmentia.qoc.workflowrunner.policy.ExecutionPolicy policy() {
        if (executionPolicy != null) return executionPolicy;
        return de.augmentia.qoc.workflowrunner.policy.ExecutionPolicyLoader.load();
    }

    /**
     * Executes a workflow and returns the result text.
     *
     * @deprecated use {@link #executeRun(WorkflowDefinition, String)} when the
     *             caller needs the run/session ID for status or resume.
     */
    @Deprecated
    public String execute(WorkflowDefinition def, String input) {
        return executeRun(def, input).result();
    }

    /**
     * Starts a workflow run and returns its identity plus the engine result.
     */
    /**
     * Resolves the run workspace from (1) the provided context's {@code _mcpOverrides},
     * (2) a {@code workspace}/workspace_path/workspacePath} key in the parsed input,
     * or (3) {@code null} (engine falls back to CWD).
     */
    /**
     * Makes the run workspace visible to deterministic nodes and factory
     * handlers. They read {@code _mcpOverrides}, not the session metadata, so
     * without this bridge they silently fell back to {@code ENGINE_WORKSPACE}.
     * Explicit node args still win because {@code mcpOptions} applies them after
     * the overrides.
     */
    private static void exposeRunWorkspace(WorkflowContext ctx, java.nio.file.Path runWorkspace) {
        if (ctx == null || runWorkspace == null) return;
        java.util.Map<String, Object> overrides = new java.util.LinkedHashMap<>();
        Object existing = ctx.getState("_mcpOverrides");
        if (existing instanceof java.util.Map<?, ?> map) {
            for (java.util.Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() != null) {
                    overrides.put(String.valueOf(entry.getKey()), entry.getValue());
                }
            }
        }
        overrides.putIfAbsent("workspace_path", runWorkspace.toString());
        ctx.setState("_mcpOverrides", overrides);
    }

    private static java.nio.file.Path resolveRunWorkspace(String input, WorkflowContext providedContext) {
        if (providedContext != null) {
            Object overrides = providedContext.getState("_mcpOverrides");
            if (overrides instanceof java.util.Map<?, ?> om) {
                for (String key : new String[]{"workspace_path", "workspace", "workspacePath"}) {
                    java.nio.file.Path resolved = workspacePath(om.get(key));
                    if (resolved != null) return resolved;
                }
            }
        }
        Object parsed = tryParseJson(input);
        if (parsed instanceof java.util.Map<?, ?> m) {
            for (String key : new String[]{"workspace_path", "workspace", "workspacePath"}) {
                java.nio.file.Path resolved = workspacePath(m.get(key));
                if (resolved != null) return resolved;
            }
        }
        return null;
    }

    /**
     * Accepts both legacy string workspaces and the structured envelope form
     * ({@code {"repo_path": "...", "branch": "..."}}).
     */
    private static java.nio.file.Path workspacePath(Object value) {
        String text = de.augmentia.qoc.workflowrunner.factory.gate.GateOptions.workspaceValue(value);
        if (text.isBlank()) return null;
        try {
            return de.augmentia.qoc.workflowrunner.factory.gate.GateOptions
                    .resolveAgainstWorkspaceRoot(java.nio.file.Path.of(text));
        } catch (Exception ignored) {
            return null;
        }
    }

    public WorkflowExecution executeRun(WorkflowDefinition def, String input) {
        return executeRun(def, input, de.augmentia.oc.engine.core.model.Principal.anonymous());
    }

    public WorkflowExecution executeRun(WorkflowDefinition def, String input, String user) {
        de.augmentia.oc.engine.core.model.Principal principal =
                (user == null || user.isBlank())
                        ? de.augmentia.oc.engine.core.model.Principal.anonymous()
                        : new de.augmentia.oc.engine.core.model.Principal(user, user, java.util.List.of(), java.util.List.of(), java.util.Map.of(), null);
        return executeRun(def, input, principal);
    }

    public WorkflowExecution executeRun(WorkflowDefinition def, String input, de.augmentia.oc.engine.core.model.Principal principal) {
        return executeRun(def, input, principal, null);
    }

    public WorkflowExecution executeRun(WorkflowDefinition def, String input,
                                        de.augmentia.oc.engine.core.model.Principal principal,
                                        WorkflowContext providedContext) {
        return executeRun(def, input, principal, providedContext, "");
    }

    /**
     * Starts a run and links it to a parent run. The parent link is persisted
     * in {@code WorkflowRunStarted} so a terminate request can cascade across a
     * process restart.
     */
    public WorkflowExecution executeRun(WorkflowDefinition def, String input,
                                        de.augmentia.oc.engine.core.model.Principal principal,
                                        WorkflowContext providedContext, String parentRunId) {
        return executeRun(def, input, principal, providedContext, parentRunId, "");
    }

    /**
     * Starts a run and links it to a parent run and parent node. The parent
     * node is persisted so a resumed parent can reuse a completed child instead
     * of executing it again.
     */
    public WorkflowExecution executeRun(WorkflowDefinition def, String input,
                                        de.augmentia.oc.engine.core.model.Principal principal,
                                        WorkflowContext providedContext, String parentRunId,
                                        String parentNodeId) {
        return executeRun(def, input, principal, providedContext, parentRunId, parentNodeId, true);
    }

    /**
     * Starts an ad-hoc run whose definition must not replace the persisted
     * workflow. A version snapshot is still written so the run remains
     * resumable after a restart.
     */
    public WorkflowExecution executeRunTransient(WorkflowDefinition def, String input, String user) {
        de.augmentia.oc.engine.core.model.Principal principal =
                (user == null || user.isBlank())
                        ? de.augmentia.oc.engine.core.model.Principal.anonymous()
                        : new de.augmentia.oc.engine.core.model.Principal(
                                user, user, java.util.List.of(), java.util.List.of(), java.util.Map.of(), null);
        return executeRun(def, input, principal, null, "", "", false);
    }

    public WorkflowExecution executeRun(WorkflowDefinition def, String input,
                                        de.augmentia.oc.engine.core.model.Principal principal,
                                        WorkflowContext providedContext, String parentRunId,
                                        String parentNodeId, boolean persistDefinition) {
        if (principal == null) principal = de.augmentia.oc.engine.core.model.Principal.anonymous();
        String workflowId = def.id();
        if (workflowId == null || workflowId.isBlank()) {
            throw new IllegalArgumentException("Workflow ID must not be blank");
        }

        // Stamp ownerId on the definition if not already set.
        String ownerId = def.ownerId();
        if (ownerId == null || ownerId.isBlank()) {
            ownerId = principal.id();
            def = new WorkflowDefinition(def.id(), def.name(), def.version(), def.status(),
                    def.nodes(), def.edges(), def.agents(), ownerId, def.systemPrompt(), def.inputSchema());
        }

        WorkflowDefinition persisted = persistDefinition ? store.save(workflowId, def) : def;
        WorkflowDefinition expanded = new SubWorkflowExpander(store).expand(persisted);
        String definitionVersion = WorkflowJson.versionId();
        String contentHash = WorkflowJson.contentHash(expanded);
        store.snapshot(workflowId, definitionVersion, expanded);

        String user = principal.id();
        java.nio.file.Path runWorkspace = resolveRunWorkspace(input, providedContext);
        // The session title must start with "workflow:" so WorkflowRunJournal.scan
        // can find it efficiently. The human-readable workflow name is carried
        // by the WorkflowRunStarted event and shown by the run API.
        SessionId session = engine.createSession("workflow:" + def.id(), user, "workspace", null, runWorkspace);
        String runId = session.value();
        JournalWorkflowEventSink sink = new JournalWorkflowEventSink(
                engine.stores().journal(), session, runId, engine.clock(), ownerId);

        String context = input == null ? "" : input;
        WorkflowContext ctx = (providedContext != null) ? providedContext : new WorkflowContext();
        ctx.setInitialPrompt(context);
        ctx.setState("lastResult", context);
        if (runWorkspace != null) {
            ctx.setState("_toolSnapshot", engine.toolSnapshotForWorkspace(runWorkspace));
            de.augmentia.oc.engine.runtime.context.ContextBuilder runCb = engine.contextBuilderForWorkspace(runWorkspace);
            if (runCb != null) ctx.setState("_contextBuilder", runCb);
        }
        exposeRunWorkspace(ctx, runWorkspace);

        // Phase 0b: structured initial input + schema validation.
        Object parsedInput = tryParseJson(context);
        if (parsedInput != null) {
            ctx.setInitialInput(parsedInput);
        } else if (context != null && !context.isBlank()) {
            // Free-text input: keep it as the initial input so downstream
            // nodes (e.g. spec completeness) can use it as a spec.
            ctx.setInitialInput(context);
        }
        Map<String, Object> inputSchema = expanded.inputSchema();
        if (inputSchema != null && !inputSchema.isEmpty() && parsedInput != null) {
            try {
                NodeContractValidator.validate(inputSchema, parsedInput);
            } catch (ContractViolationException e) {
                throw new IllegalArgumentException("Input does not match inputSchema: " + e.path() + " " + e.getMessage(), e);
            }
        }

        if (!runControl.tryActivate(runId)) {
            throw new IllegalStateException("Workflow run is still active: " + runId);
        }
        try {
            // Register before the durable RunStarted event becomes visible, so a
            // terminate request cannot miss the live run.
            runControl.register(runId, parentRunId, session.value());
            sink.runStarted(workflowId, definitionVersion, contentHash, context, def.name(), parentRunId,
                    WorkflowJson.agentConfigHash(expanded), parentNodeId);

            return run(session, runId, expanded, ctx, context, sink, true, principal, parentRunId);
        } finally {
            runControl.deactivate(runId);
        }
    }

    /**
     * Resumes an unfinished run from the last durable node completion.
     */
    public WorkflowExecution resume(String runId) {
        return resume(runId, null, null);
    }

    /**
     * Resumes an unfinished run with an optional HITL decision.
     *
     * @param hitlDecision one of the supported HITL decisions, or {@code null}
     *                     for a recovery resume without a human decision
     * @param hitlFeedback human feedback text for rework/rejection/continue
     */
    public WorkflowExecution resume(String runId, String hitlDecision, String hitlFeedback) {
        String normalizedDecision = hitlDecision == null ? null
                : hitlDecision.trim().toLowerCase(java.util.Locale.ROOT);
        if (normalizedDecision != null && !normalizedDecision.isBlank()
                && !HITL_DECISIONS.contains(normalizedDecision)) {
            throw new IllegalArgumentException("Unsupported HITL decision: " + hitlDecision);
        }

        SessionId session;
        try {
            session = SessionId.parse(runId);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid workflow run id: " + runId, e);
        }

        // Atomically claim the run slot before reading the journal. Two
        // concurrent resumes would otherwise both see active=false, both
        // release the live claim, and both start the same graph.
        if (!runControl.tryActivate(runId)) {
            throw new IllegalStateException("Workflow run is still active: " + runId);
        }
        ClaimLease claimLease = null;
        try {
        WorkflowRunJournal journal = new WorkflowRunJournal(engine);
        WorkflowRunSnapshot snapshot = journal.load(session)
                .orElseThrow(() -> new IllegalArgumentException("Workflow run not found: " + runId));
        if (snapshot.active()) {
            throw new IllegalStateException("Workflow run is still active: " + runId);
        }
        if ("COMPLETED".equalsIgnoreCase(snapshot.status())) {
            throw new IllegalStateException("Workflow run is already completed: " + runId);
        }
        if ("TERMINATED".equalsIgnoreCase(snapshot.status())
                || "CANCELLED".equalsIgnoreCase(snapshot.status())) {
            throw new IllegalStateException("Workflow run was terminated: " + runId);
        }

        WorkflowDefinition definition = loadDefinition(snapshot);
        if (definition == null) {
            throw new IllegalStateException("Workflow definition not found for run: " + runId);
        }
        String currentAgentHash = WorkflowJson.agentConfigHash(definition);
        if (!snapshot.agentConfigHash().isBlank()
                && !snapshot.agentConfigHash().equals(currentAgentHash)) {
            throw new IllegalStateException("Agent configuration changed since run start: " + runId);
        }

        WorkflowContext ctx = new WorkflowContext();
        ctx.restore(snapshot.nodeOutputs(), snapshot.workflowState(), snapshot.currentNodeId(),
                snapshot.input());
        java.nio.file.Path resumeWorkspace = resolveRunWorkspace(snapshot.input(), ctx);
        if (resumeWorkspace == null) {
            resumeWorkspace = engine.session(session)
                    .map(info -> info.location().directory())
                    .orElse(null);
        }
        exposeRunWorkspace(ctx, resumeWorkspace);
        if (resumeWorkspace != null) {
            ctx.setState("_toolSnapshot", engine.toolSnapshotForWorkspace(resumeWorkspace));
            de.augmentia.oc.engine.runtime.context.ContextBuilder resumeCb =
                    engine.contextBuilderForWorkspace(resumeWorkspace);
            if (resumeCb != null) ctx.setState("_contextBuilder", resumeCb);
        }
        // Loop/guard routing is transient. It must never override the resume
        // anchor; a stale value from a cycle before the pause would replay the
        // wrong graph segment.
        ctx.setState("nextNode", null);
        // A decision from an earlier pause must not leak into this resume.
        ctx.setState("hitl_decision", null);
        ctx.setState("hitl_feedback", null);
        if (normalizedDecision != null && !normalizedDecision.isBlank()) {
            ctx.setState("hitl_decision", normalizedDecision);
            if (hitlFeedback != null) {
                ctx.setState("hitl_feedback", hitlFeedback);
            }
        }

        // A crashed process may leave a claim behind. Take it over only when it
        // is demonstrably stale and only if no other instance won the atomic
        // release/re-acquire race. A live claim is never deleted unconditionally.
        claimLease = new ClaimLease(engine.stores().claims(), acquireResumeClaim(session),
                engine.clock(), () -> runControl.terminate(runId));
        String resumeOwner = "";
        try {
            de.augmentia.oc.engine.core.model.SessionInfo info = engine.session(session).orElse(null);
            if (info != null && info.ownerId() != null) resumeOwner = info.ownerId();
        } catch (RuntimeException ignored) {
        }
        runControl.register(runId, snapshot.parentRunId(), session.value());
        JournalWorkflowEventSink sink = new JournalWorkflowEventSink(
                engine.stores().journal(), session, runId, engine.clock(), resumeOwner);
        sink.runResumed(snapshot.resumeCount() + 1);

        LOG.info("Resuming workflow run {} at node {} (attempt {})",
                runId, snapshot.currentNodeId(), snapshot.resumeCount() + 1);
        de.augmentia.oc.engine.core.model.Principal resumePrincipal =
                de.augmentia.oc.engine.core.model.Principal.anonymous();
        try {
            de.augmentia.oc.engine.core.model.SessionInfo info = engine.session(session).orElse(null);
            if (info != null && info.ownerId() != null && !info.ownerId().isBlank()) {
                resumePrincipal = new de.augmentia.oc.engine.core.model.Principal(
                        info.ownerId(), info.ownerId(), java.util.List.of(), java.util.List.of(),
                        java.util.Map.of(), null);
            }
        } catch (RuntimeException ignored) {
        }
        return run(session, runId, definition, ctx, snapshot.input(), sink, false,
                resumePrincipal, snapshot.parentRunId(), true);
        } finally {
            if (claimLease != null) claimLease.close();
            runControl.deactivate(runId);
        }
    }

    private de.augmentia.oc.engine.core.model.Claim acquireResumeClaim(SessionId session) {
        var claims = engine.stores().claims();
        var now = engine.clock().now();
        var acquired = claims.acquire(session, now);
        if (acquired.isPresent()) return acquired.orElseThrow();

        var existing = claims.open().stream()
                .filter(c -> c.sessionId().equals(session))
                .findFirst().orElse(null);
        // Without a heartbeat, a fixed stale window is a deliberate trade-off.
        // Keep it conservative so long-running nodes are not stolen at the
        // first opportunity; operators can still terminate and resume manually.
        var staleBefore = now.minus(java.time.Duration.ofMinutes(30));
        if (existing == null || existing.claimedAt().isAfter(staleBefore)) {
            throw new IllegalStateException("Workflow run is still active: " + session.value());
        }
        if (!claims.releaseIfClaimedAt(session, existing.claimedAt())) {
            throw new IllegalStateException("Workflow run is still active: " + session.value());
        }
        return claims.acquire(session, now).orElseThrow(
                () -> new IllegalStateException("Workflow run is still active: " + session.value()));
    }

    private WorkflowExecution run(SessionId session, String runId, WorkflowDefinition definition,
                                  WorkflowContext ctx, String input,
                                  WorkflowEventSink sink, boolean storePrompt) {
        return run(session, runId, definition, ctx, input, sink, storePrompt,
                Principal.anonymous(), "");
    }

    private WorkflowExecution run(SessionId session, String runId, WorkflowDefinition definition,
                                  WorkflowContext ctx, String input,
                                  WorkflowEventSink sink, boolean storePrompt,
                                  de.augmentia.oc.engine.core.model.Principal principal) {
        return run(session, runId, definition, ctx, input, sink, storePrompt, principal, "");
    }

    private WorkflowExecution run(SessionId session, String runId, WorkflowDefinition definition,
                                  WorkflowContext ctx, String input,
                                  WorkflowEventSink sink, boolean storePrompt,
                                  de.augmentia.oc.engine.core.model.Principal principal,
                                  String parentRunId) {
        return run(session, runId, definition, ctx, input, sink, storePrompt, principal, parentRunId, false);
    }

    private WorkflowExecution run(SessionId session, String runId, WorkflowDefinition definition,
                                  WorkflowContext ctx, String input,
                                  WorkflowEventSink sink, boolean storePrompt,
                                  de.augmentia.oc.engine.core.model.Principal principal,
                                  String parentRunId, boolean claimHeld) {
        if (principal == null) principal = de.augmentia.oc.engine.core.model.Principal.anonymous();
        runControl.register(runId, parentRunId, session.value());
        ctx.setInitialPrompt(input == null ? "" : input);
        // Wall-clock accounting for the execution policy: the gate measures
        // elapsed time against this stamp. It is kept in a state key that the
        // journal may replay on resume; if it is absent (first run, or a journal
        // that never captured it) the clock starts now.
        if (ctx.getState("startedAtMillis") == null) {
            ctx.setState("startedAtMillis", engine.clock().now().toEpochMilli());
        }
        DefaultNodeDispatcher dispatcher = new DefaultNodeDispatcher(engine, store, mcpManager, agentStore,
                principal, session.value(), defaultContextTask, catalog, runId, nodeContributors)
                .withMaxNodeRepetitions(maxNodeRepetitions);
        WorkflowPolicyGate policyGate = new WorkflowPolicyGate(policy());
        RunTerminationProbe terminationProbe = id -> {
            try {
                return new WorkflowRunJournal(engine).load(id)
                        .map(snapshot -> "TERMINATED".equalsIgnoreCase(snapshot.status()))
                        .orElse(false);
            } catch (RuntimeException e) {
                return false;
            }
        };
        WorkflowStepProviderImpl provider = new WorkflowStepProviderImpl(
                definition, dispatcher, sink, maxNodeRepetitions, policyGate, runId, runControl,
                terminationProbe);

        try {
            EngineResult result = engine.runPrompt(
                    session, "workflow:" + definition.id(), input,
                    workflowConfig(definition), storePrompt, provider, ctx, principal, null, claimHeld);

            // A terminate request wins over a late COMPLETED/FAILED result.
            if (isTerminated(runId)) {
                sink.runFinished("TERMINATED");
                return new WorkflowExecution(runId, session.value(), result.text(), "TERMINATED",
                        false, false, null);
            }
            if (result.failed()) {
                sink.runFailed(new SessionError.Unknown("workflow",
                        result.errorMessage() == null ? "workflow failed" : result.errorMessage()));
                return new WorkflowExecution(runId, session.value(), result.text(), result.finish(),
                        true, false, result.errorMessage());
            }
            if (result.paused()) {
                sink.runFinished("PAUSED");
                return new WorkflowExecution(runId, session.value(), result.text(), "PAUSED",
                        false, true, null, result.approvalId(), "");
            }
            sink.runFinished("COMPLETED");
            return new WorkflowExecution(runId, session.value(), result.text(), result.finish(),
                    false, false, null);
        } catch (Aborted e) {
            // An abort can also come from a permission rejection; only a
            // terminate flag or an interrupted thread is a user termination.
            if (isTerminated(runId)) {
                sink.runFinished("TERMINATED");
                return new WorkflowExecution(runId, session.value(), "", "TERMINATED",
                        false, false, null);
            }
            sink.runFailed(new SessionError.Unknown("workflow", e.getMessage()));
            return new WorkflowExecution(runId, session.value(), "", "FAILED",
                    true, false, e.getMessage());
        } catch (RuntimeException e) {
            if (isTerminated(runId)) {
                sink.runFinished("TERMINATED");
                return new WorkflowExecution(runId, session.value(), "", "TERMINATED",
                        false, false, null);
            }
            sink.runFailed(new SessionError.Unknown("workflow", e.getMessage()));
            return new WorkflowExecution(runId, session.value(), "", "FAILED",
                    true, false, e.getMessage());
        } finally {
            runControl.deactivate(runId);
            runControl.unregister(runId);
        }
    }

    /**
     * A run counts as terminated when the cooperative flag is set or the
     * executing thread was interrupted. The flag is authoritative because a
     * blocking provider or tool may consume the interrupt.
     */
    private boolean isTerminated(String runId) {
        return runControl.isTerminated(runId) || Thread.currentThread().isInterrupted();
    }

    private WorkflowDefinition loadDefinition(WorkflowRunSnapshot snapshot) {
        WorkflowDefinition definition = store.version(snapshot.workflowId(), snapshot.definitionVersion());
        if (definition == null) {
            definition = store.findByHash(snapshot.workflowId(), snapshot.contentHash());
        }
        if (definition == null) {
            definition = store.get(snapshot.workflowId());
        }
        return definition;
    }

    private QocEngine.AgentConfig workflowConfig(WorkflowDefinition definition) {
        String name = "workflow:" + definition.id();
        return new QocEngine.AgentConfig(name, null, 0.3, 4096, 1.0, null,
                List.of(), List.of(), List.of(), List.of(), false, Option.none());
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    /** Best-effort: parse input as JSON. Returns null if not JSON or blank. */
    private static Object tryParseJson(String input) {
        if (input == null || input.isBlank()) return null;
        String trimmed = input.trim();
        if (!(trimmed.startsWith("{") || trimmed.startsWith("["))) return null;
        try {
            return JSON.readValue(trimmed, Object.class);
        } catch (Exception e) {
            return null;
        }
    }
}
