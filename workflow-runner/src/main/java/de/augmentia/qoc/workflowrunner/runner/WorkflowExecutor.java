package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.oc.engine.core.model.EngineResult;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.SessionError;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.runtime.QocEngine;
import de.augmentia.oc.engine.runtime.tool.mcp.McpServerManager;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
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

    private final QocEngine engine;
    private final WorkflowDefinitionStore store;
    private final McpServerManager mcpManager;
    private final de.augmentia.qoc.workflowrunner.store.AgentStorePort agentStore;
    private final int maxNodeRepetitions;
    private final String defaultContextTask;
    private final de.augmentia.qoc.workflowrunner.policy.ExecutionPolicy executionPolicy;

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
        this.engine = engine;
        this.store = store;
        this.mcpManager = mcpManager;
        this.agentStore = agentStore;
        this.maxNodeRepetitions = Math.max(1, maxNodeRepetitions);
        this.defaultContextTask = (defaultContextTask == null || defaultContextTask.isBlank()) ? "start" : defaultContextTask;
        this.executionPolicy = executionPolicy;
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
    private static java.nio.file.Path resolveRunWorkspace(String input, WorkflowContext providedContext) {
        if (providedContext != null) {
            Object overrides = providedContext.getState("_mcpOverrides");
            if (overrides instanceof java.util.Map<?, ?> om) {
                for (String key : new String[]{"workspace_path", "workspace", "workspacePath"}) {
                    Object v = om.get(key);
                    if (v != null && !String.valueOf(v).isBlank()) {
                        try { return java.nio.file.Path.of(String.valueOf(v).trim()).toAbsolutePath().normalize(); }
                        catch (Exception ignored) {}
                    }
                }
            }
        }
        Object parsed = tryParseJson(input);
        if (parsed instanceof java.util.Map<?, ?> m) {
            for (String key : new String[]{"workspace_path", "workspace", "workspacePath"}) {
                Object v = m.get(key);
                if (v != null && !String.valueOf(v).isBlank()) {
                    try { return java.nio.file.Path.of(String.valueOf(v).trim()).toAbsolutePath().normalize(); }
                    catch (Exception ignored) {}
                }
            }
        }
        return null;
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

    public WorkflowExecution executeRun(WorkflowDefinition def, String input, de.augmentia.oc.engine.core.model.Principal principal, WorkflowContext providedContext) {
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

        WorkflowDefinition persisted = store.save(workflowId, def);
        WorkflowDefinition expanded = new SubWorkflowExpander(store).expand(persisted);
        String definitionVersion = WorkflowJson.versionId();
        String contentHash = WorkflowJson.contentHash(expanded);
        store.snapshot(workflowId, definitionVersion, expanded);

        String user = principal.id();
        java.nio.file.Path runWorkspace = resolveRunWorkspace(input, providedContext);
        // Title uses the workflow name (not the id) so chat/runs display a human-readable name.
        SessionId session = engine.createSession(def.name(), user, "workspace", null, runWorkspace);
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

        sink.runStarted(workflowId, definitionVersion, contentHash, context, def.name());

        return run(session, runId, expanded, ctx, context, sink, true, principal);
    }

    /**
     * Resumes an unfinished run from the last durable node completion.
     */
    public WorkflowExecution resume(String runId) {
        return resume(runId, null, null);
    }

    /**
     * Resumes an unfinished run with an optional HITL decision.
     * @param hitlDecision "approve", "rework", or "rejected" (null = auto-resume)
     * @param hitlFeedback Human feedback text for rework/rejected
     */
    public WorkflowExecution resume(String runId, String hitlDecision, String hitlFeedback) {
        SessionId session;
        try {
            session = SessionId.parse(runId);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid workflow run id: " + runId, e);
        }

        WorkflowRunJournal journal = new WorkflowRunJournal(engine);
        WorkflowRunSnapshot snapshot = journal.load(session)
                .orElseThrow(() -> new IllegalArgumentException("Workflow run not found: " + runId));
        if (snapshot.active()) {
            throw new IllegalStateException("Workflow run is still active: " + runId);
        }
        if ("COMPLETED".equalsIgnoreCase(snapshot.status())) {
            throw new IllegalStateException("Workflow run is already completed: " + runId);
        }

        WorkflowDefinition definition = loadDefinition(snapshot);
        if (definition == null) {
            throw new IllegalStateException("Workflow definition not found for run: " + runId);
        }

        WorkflowContext ctx = new WorkflowContext();
        ctx.restore(snapshot.nodeOutputs(), snapshot.workflowState(), snapshot.currentNodeId(),
                snapshot.input());
        // Store HITL decision in context for the HITL node to read.
        if (hitlDecision != null && !hitlDecision.isBlank()) {
            ctx.setState("hitl_decision", hitlDecision);
            if (hitlFeedback != null) {
                ctx.setState("hitl_feedback", hitlFeedback);
            }
        }

        // A crashed process leaves a claim behind. It is released here because
        // the journal proved that no coordinator is active for this session.
        engine.stores().claims().release(session);

        String resumeOwner = snapshot == null ? "" : "";
        try {
            de.augmentia.oc.engine.core.model.SessionInfo info = engine.session(session).orElse(null);
            if (info != null && info.ownerId() != null) resumeOwner = info.ownerId();
        } catch (RuntimeException ignored) {
        }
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
        return run(session, runId, definition, ctx, snapshot.input(), sink, false, resumePrincipal);
    }

    private WorkflowExecution run(SessionId session, String runId, WorkflowDefinition definition,
                                  WorkflowContext ctx, String input,
                                  WorkflowEventSink sink, boolean storePrompt) {
        return run(session, runId, definition, ctx, input, sink, storePrompt, Principal.anonymous());
    }

    private WorkflowExecution run(SessionId session, String runId, WorkflowDefinition definition,
                                  WorkflowContext ctx, String input,
                                  WorkflowEventSink sink, boolean storePrompt,
                                  de.augmentia.oc.engine.core.model.Principal principal) {
        if (principal == null) principal = de.augmentia.oc.engine.core.model.Principal.anonymous();
        ctx.setInitialPrompt(input == null ? "" : input);
        // Wall-clock accounting for the execution policy: the gate measures
        // elapsed time against this stamp. It is kept in a state key that the
        // journal may replay on resume; if it is absent (first run, or a journal
        // that never captured it) the clock starts now.
        if (ctx.getState("startedAtMillis") == null) {
            ctx.setState("startedAtMillis", engine.clock().now().toEpochMilli());
        }
        NodeDispatcher dispatcher = new DefaultNodeDispatcher(engine, store, mcpManager, agentStore, principal, session.value(), defaultContextTask);
        WorkflowPolicyGate policyGate = new WorkflowPolicyGate(policy());
        WorkflowStepProviderImpl provider = new WorkflowStepProviderImpl(
                definition, dispatcher, sink, maxNodeRepetitions, policyGate);

        try {
            EngineResult result = engine.runPrompt(
                    session, "workflow:" + definition.id(), input,
                    workflowConfig(definition), storePrompt, provider, ctx, principal);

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
        } catch (RuntimeException e) {
            sink.runFailed(new SessionError.Unknown("workflow", e.getMessage()));
            return new WorkflowExecution(runId, session.value(), "", "FAILED",
                    true, false, e.getMessage());
        }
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
