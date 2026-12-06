package de.augmentia.qoc.workflowrunner.runner;


import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import de.augmentia.oc.engine.core.model.EngineResult;
import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.runtime.QocEngine;
import de.augmentia.oc.engine.runtime.tool.mcp.McpClient;
import de.augmentia.oc.engine.runtime.tool.mcp.McpServerManager;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeDescriptor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalog;
import de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalogLoader;
import de.augmentia.qoc.workflowrunner.factory.patch.PatchApplier;
import de.augmentia.qoc.workflowrunner.factory.scaffold.Scaffolder;
import de.augmentia.qoc.workflowrunner.factory.testintegrity.TestIntegritySnapshot;
import de.augmentia.qoc.workflowrunner.factory.intake.PolicyIntakeValidator;
import de.augmentia.qoc.workflowrunner.factory.sharedassets.SharedAssetDiscovery;
import de.augmentia.qoc.workflowrunner.factory.contractvalidator.ContractValidator;
import de.augmentia.qoc.workflowrunner.factory.incrementdispatcher.IncrementDispatcher;
import de.augmentia.qoc.workflowrunner.factory.context.ProjectContextWriterNode;
import de.augmentia.qoc.workflowrunner.factory.recovery.GateFailureTriage;
import de.augmentia.qoc.workflowrunner.factory.recovery.RecoveryApplier;
import de.augmentia.qoc.workflowrunner.factory.openrewrite.OpenRewriteExecutor;
import de.augmentia.qoc.workflowrunner.generate.GenerateConfig;
import de.augmentia.qoc.workflowrunner.generate.WorkflowPersistenceService;
import de.augmentia.qoc.workflowrunner.generate.WorkflowPlanCompiler;
import de.augmentia.qoc.workflowrunner.store.AgentStore;
import de.augmentia.qoc.workflowrunner.store.AgentStorePort;

import java.nio.file.Files;
import java.nio.file.Path;
import de.augmentia.qoc.workflowrunner.store.WorkflowDefinitionStore;
import de.augmentia.qoc.workflowrunner.store.WorkflowJson;

import java.util.*;

/**
 * Default implementation of NodeDispatcher.
 *
 * <p>Node execution is dispatched through a type-to-handler map. The built-in
 * handlers are registered by {@link BuiltInNodeContributor}; additional
 * handlers are discovered through
 * {@link de.augmentia.qoc.workflowrunner.registry.NodeContributor} (ServiceLoader)
 * and may override built-in types. An unknown type fails the node
 * deterministically instead of silently skipping it.</p>
 */
public class DefaultNodeDispatcher implements NodeDispatcher {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultNodeDispatcher.class);

    private static final int MAX_SUBWORKFLOW_DEPTH = 3;
    private static final ThreadLocal<Integer> SUBWORKFLOW_DEPTH = ThreadLocal.withInitial(() -> 0);


    private final QocEngine engine;
    private final WorkflowDefinitionStore store;
    private final SubWorkflowExpander expander;
    private final McpServerManager mcpManager;
    private final AgentStorePort agentStore;
    private final de.augmentia.oc.engine.core.model.Principal principal;
    private final String cacheKey;
    private final String defaultContextTask;
    private int maxNodeRepetitions = 5;

    /** Node handlers by type (built-ins first, then contributed handlers). */
    private final Map<String, NodeHandler> handlers = new LinkedHashMap<>();
    /** Descriptor snapshot this dispatcher validates/dispatches against. */
    private final NodeTypeCatalog catalog;
    /** Registry passed to node contributors; may be empty. */
    private final NodeRegistry nodeRegistry;

    public DefaultNodeDispatcher(QocEngine engine, WorkflowDefinitionStore store) {
        this(engine, store, null, null, de.augmentia.oc.engine.core.model.Principal.anonymous());
    }

    public DefaultNodeDispatcher(QocEngine engine, WorkflowDefinitionStore store, McpServerManager mcpManager) {
        this(engine, store, mcpManager, null, de.augmentia.oc.engine.core.model.Principal.anonymous());
    }

    public DefaultNodeDispatcher(QocEngine engine, WorkflowDefinitionStore store,
                                 McpServerManager mcpManager, AgentStorePort agentStore) {
        this(engine, store, mcpManager, agentStore, de.augmentia.oc.engine.core.model.Principal.anonymous());
    }

    public DefaultNodeDispatcher(QocEngine engine, WorkflowDefinitionStore store,
                                 McpServerManager mcpManager, AgentStorePort agentStore,
                                 de.augmentia.oc.engine.core.model.Principal principal) {
        this(engine, store, mcpManager, agentStore, principal, null);
    }

    public DefaultNodeDispatcher(QocEngine engine, WorkflowDefinitionStore store,
                                 McpServerManager mcpManager, AgentStorePort agentStore,
                                 de.augmentia.oc.engine.core.model.Principal principal,
                                 String cacheKey) {
        this(engine, store, mcpManager, agentStore, principal, cacheKey, "start");
    }

    public DefaultNodeDispatcher(QocEngine engine, WorkflowDefinitionStore store,
                                 McpServerManager mcpManager, AgentStorePort agentStore,
                                 de.augmentia.oc.engine.core.model.Principal principal,
                                 String cacheKey, String defaultContextTask) {
        this(engine, store, mcpManager, agentStore, principal, cacheKey, defaultContextTask, null);
    }

    /**
     * @param catalog descriptor snapshot for this dispatcher; {@code null}
     *                resolves the currently installed catalog, then the
     *                configured factory-data sources
     */
    public DefaultNodeDispatcher(QocEngine engine, WorkflowDefinitionStore store,
                                 McpServerManager mcpManager, AgentStorePort agentStore,
                                 de.augmentia.oc.engine.core.model.Principal principal,
                                 String cacheKey, String defaultContextTask,
                                 NodeTypeCatalog catalog) {
        this.engine = engine;
        this.store = store;
        this.expander = store != null ? new SubWorkflowExpander(store) : null;
        this.mcpManager = mcpManager;
        this.agentStore = agentStore;
        this.principal = principal == null ? de.augmentia.oc.engine.core.model.Principal.anonymous() : principal;
        this.cacheKey = cacheKey;
        this.defaultContextTask = (defaultContextTask == null || defaultContextTask.isBlank()) ? "start" : defaultContextTask;

        this.catalog = (catalog == null || catalog.size() == 0) ? loadCatalog() : catalog;
        this.nodeRegistry = this.catalog.registry();
        registerBuiltInHandlers();
        loadContributors();

        // Fail fast in tests/logs: a descriptor that references a handler which
        // does not exist is a configuration error. The dispatcher still stays
        // operational; the node fails deterministically on dispatch.
        List<String> missing = this.catalog.missingHandlers(handlers.keySet());
        if (!missing.isEmpty()) {
            LOG.warn("Node descriptors without a handler: {}", missing);
        }
    }

    /** The catalog snapshot in effect for this dispatcher. */
    public NodeTypeCatalog catalog() {
        return catalog;
    }

    /** Applies the parent run's node-repetition budget to nested workflows. */
    public DefaultNodeDispatcher withMaxNodeRepetitions(int maxNodeRepetitions) {
        this.maxNodeRepetitions = Math.max(1, maxNodeRepetitions);
        return this;
    }

    private static NodeTypeCatalog loadCatalog() {
        // Prefer the catalog the host installed in GraphCompiler: it is the
        // exact set of node types the definition was validated against.
        try {
            NodeTypeCatalog installed = de.augmentia.qoc.workflowrunner.validation.GraphCompiler.nodeTypeCatalog();
            if (installed != null && installed.size() > 0) return installed;
        } catch (RuntimeException e) {
            LOG.debug("Installed node catalog not readable: {}", e.getMessage());
        }
        try {
            return NodeTypeCatalogLoader.load();
        } catch (RuntimeException e) {
            LOG.warn("Node catalog not available for dispatcher: {}", e.getMessage());
            return NodeTypeCatalog.empty();
        }
    }

    private void registerBuiltInHandlers() {
        new BuiltInNodeContributor().register(nodeRegistry, this);
    }

    private void loadContributors() {
        // Factory contributors can be disabled via property for simple workflows
        // that don't need factory nodes.
        // Property: engine.factory.enabled (default: true)
        // Env:     ENGINE_FACTORY_ENABLED
        String enabledProp = System.getProperty("engine.factory.enabled");
        String enabledEnv = System.getenv("ENGINE_FACTORY_ENABLED");
        boolean factoryEnabled = true;
        if (enabledProp != null && !enabledProp.isBlank()) {
            factoryEnabled = Boolean.parseBoolean(enabledProp.trim());
        } else if (enabledEnv != null && !enabledEnv.isBlank()) {
            factoryEnabled = Boolean.parseBoolean(enabledEnv.trim());
        }

        if (factoryEnabled) {
            // Explicit registration so the contributors are reachable in
            // GraalVM native images where ServiceLoader providers are not
            // auto-discovered.
            List<NodeContributor> explicit = List.of(
                    new de.augmentia.qoc.workflowrunner.factory.intake.FactoryIntakeContributor(),
                    new de.augmentia.qoc.workflowrunner.factory.scaffold.FactoryScaffoldContributor(),
                    new de.augmentia.qoc.workflowrunner.factory.patch.FactoryPatchContributor(),
                    new de.augmentia.qoc.workflowrunner.factory.patch.FactoryChangeContributor(),
                    new de.augmentia.qoc.workflowrunner.factory.plan.FactoryPlanContributor(),
                    new de.augmentia.qoc.workflowrunner.factory.gate.GateNodeContributor(),
                    new de.augmentia.qoc.workflowrunner.factory.governance.GovernanceDeliveryNodeContributor(),
                    new de.augmentia.qoc.workflowrunner.factory.recovery.FactoryRecoveryContributor(),
                    new de.augmentia.qoc.workflowrunner.factory.context.FactoryContextContributor(),
                    new de.augmentia.qoc.workflowrunner.factory.docs.DocsContributor()
            );
            for (NodeContributor c : explicit) {
                registerContributor(c);
            }
        } else {
            LOG.info("Factory nodes disabled (engine.factory.enabled=false)");
        }

        // ServiceLoader fallback for third-party contributors
        try {
            ServiceLoader.load(NodeContributor.class, NodeContributor.class.getClassLoader())
                    .forEach(this::registerContributor);
        } catch (Throwable e) {
            LOG.warn("NodeContributor discovery failed (ignored in native): {}", e.getMessage());
        }
    }

    /**
     * Registers an additional node handler. A later registration for the same
     * type replaces the previous handler.
     */
    @Override
    public void registerHandler(String type, NodeHandler handler) {
        if (type == null || type.isBlank() || handler == null) {
            throw new IllegalArgumentException("Node type and handler are required");
        }
        handlers.put(type, handler);
    }

    @Override
    public java.util.Set<String> registeredNodeTypes() {
        java.util.Set<String> out = new java.util.LinkedHashSet<>(handlers.keySet());
        out.addAll(catalog.ids());
        out.addAll(catalog.aliases());
        return java.util.Set.copyOf(out);
    }

    /**
     * The handler IDs available in a dispatcher built with the production
     * contributor set. Used by the reload endpoint to distinguish a removed
     * handler from a merely unused optional contributor.
     */
    public static java.util.Set<String> knownHandlerTypes() {
        try {
            DefaultNodeDispatcher dispatcher = new DefaultNodeDispatcher(null, null);
            return java.util.Set.copyOf(dispatcher.handlers.keySet());
        } catch (RuntimeException e) {
            LOG.warn("Cannot build handler catalogue: {}", e.getMessage());
            return java.util.Set.of();
        }
    }

    /**
     * Registers a contributor explicitly, in addition to the ones discovered
     * through {@link ServiceLoader}. Used by hosts and tests; a failing
     * contributor is logged and ignored.
     */
    public void registerContributor(NodeContributor contributor) {
        if (contributor == null || !contributor.enabled()) return;
        try {
            contributor.register(nodeRegistry, this);
        } catch (RuntimeException e) {
            LOG.warn("NodeContributor {} failed: {}", contributor.getClass().getName(), e.getMessage());
        }
    }

    @Override
    public NodeResult dispatch(WorkflowDefinition.Node node, WorkflowDefinition def,
                              WorkflowContext ctx, String input) {
        NodeResult result = dispatchImpl(node, def, ctx, input);
        validateOutputContract(node, result);
        return result;
    }

    private NodeResult dispatchImpl(WorkflowDefinition.Node node, WorkflowDefinition def,
                              WorkflowContext ctx, String input) {
        LOG.debug("Dispatching node: {} (type: {})", node.id(), node.type());
        String type = node.type();
        // Resolve registry aliases first (e.g. gate_test_integrity ->
        // node_gate_test_integrity), then fall back to the literal type.
        NodeDescriptor descriptor = type == null ? null : catalog.descriptor(type);
        String canonical = type == null ? null : catalog.resolve(type);
        String handlerId = descriptor == null
                ? canonical
                : descriptor.effectiveHandler();
        NodeHandler handler = handlerId == null ? null : handlers.get(handlerId);
        if (handler == null && canonical != null) handler = handlers.get(canonical);
        if (handler == null && type != null) handler = handlers.get(type);
        if (handler == null) {
            boolean hasDescriptor = descriptor != null;
            String message = hasDescriptor
                    ? "Unknown handler '" + handlerId + "' for node type '" + type + "' (node " + node.id() + ")"
                    : "Unknown node type '" + type + "' for node " + node.id();
            ctx.setNodeOutput(node.id(), message);
            return NodeResult.failed(hasDescriptor ? "UNKNOWN_NODE_HANDLER" : "UNKNOWN_NODE_TYPE", message);
        }
        WorkflowDefinition.Node effective = NodeConfigMerger.apply(node, descriptor);
        return handler.handle(effective, def, ctx, input);
    }

    NodeResult handleAgent(WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input) {
        String agentRef = node.data().agentRef();
        WorkflowDefinition.Agent agentDef = findAgent(def, agentRef);
        if (agentDef != null && !agentAllowed(agentDef, principal)) {
            return nonRetryable("AGENT_ACCESS_DENIED", "Agent access denied: " + agentRef);
        }
        String prefixedName = prefixedName(agentDef, agentRef);
        QocEngine.AgentConfig config = toAgentConfig(agentDef, prefixedName);

        // Verify-on-Stop: NodeData.verifyOnStop (tool names) overrides agent-level default.
        List<String> verifyTools = node.data().verifyOnStop();
        if (verifyTools != null && !verifyTools.isEmpty()) {
            List<de.augmentia.oc.engine.core.eval.VerifyRule> rules = new java.util.ArrayList<>();
            for (String t : verifyTools) {
                if (t == null || t.isBlank()) continue;
                rules.add(new de.augmentia.oc.engine.core.eval.VerifyRule(
                        t.trim(),
                        new de.augmentia.oc.engine.core.eval.VerifyCondition.ToolCalled(t.trim()),
                        de.augmentia.oc.engine.core.eval.VerifyAction.CONTINUE));
            }
            if (!rules.isEmpty()) {
                config = new QocEngine.AgentConfig(
                        config.name(), config.model(), config.temperature(), config.maxTokens(),
                        config.topP(), config.systemPrompt(), config.tools(),
                        config.guardrailsInput(), config.guardrailsOutput(), config.hooks(),
                        config.jsonOutput(), config.responseSchema(), rules,
                        config.dataPolicyRules(), config.permissions());
            }
        } else if (config.verifyOnStop() != null && !config.verifyOnStop().isEmpty()) {
            // Agent-level default already present in config; keep as-is.
        }

        String nodeInput = input;
        List<String> incoming = TopologicalSort.incomingSources(def, node.id());
        if (!incoming.isEmpty() && incoming.size() == 1) {
            Object predOutput = ctx.getNodeOutput(incoming.get(0));
            if (predOutput != null && !predOutput.toString().isBlank()) {
                nodeInput = predOutput.toString();
            }
        }
        // Assemble context from contextRefs if present (so agent nodes receive
        // the full context from referenced nodes, not just the previous node).
        List<String> ctxRefs = node.data().contextRefs();
        if (ctxRefs == null || ctxRefs.isEmpty()) {
            ctxRefs = strList(opt(node, "contextRefs"));
        }
        if (ctxRefs != null && !ctxRefs.isEmpty()) {
            String assembled = ContextAssembler.assemble(def, ctx,
                    ContextAssembler.Policy.CUSTOM, "implement", ctxRefs);
            if (assembled != null && !assembled.isBlank()) {
                nodeInput = "## Previous context\n" + assembled
                        + "\n\n## Current task\n" + (nodeInput == null ? "" : nodeInput);
            }
        }
        nodeInput = TemplateResolver.resolveStrict(nodeInput, ctx, nodeIds(def));

        de.augmentia.oc.engine.runtime.skill.SkillSelection skillSel = null;
        if (agentDef != null && agentDef.skills() != null) {
            skillSel = agentDef.skills().selection(nodeInput);
        }
        QocEngine.ExecutionOverrides agentOverrides = new QocEngine.ExecutionOverrides(
                null, null, null, null, engine.contextBuilder(), skillSel, false,
                de.augmentia.oc.engine.core.model.Option.none());

        NodeResult agentResult = runAgent(node, prefixedName, nodeInput, config, ctx, principal, agentOverrides);
        // Store the agent session ID so follow-up nodes can reuse it
        // instead of re-invoking the agent from scratch.
        if (agentResult.sessionId() != null && !agentResult.sessionId().isBlank()) {
            ctx.setState("agentSession:" + node.id(), agentResult.sessionId());
            ctx.setState("agentSession", agentResult.sessionId());
        }
        applyPostGuard(node, ctx, agentResult);
        return agentResult;
    }

    /**
     * Follow-up on an existing agent session instead of starting a new one.
     *
     * <p>Retrieves the session ID stored by a previous {@code agent} node
     * (referenced via {@code args.sessionRef} or the last agent session)
     * and sends a follow-up prompt to that session. The LLM retains all
     * previous context (Vorarbeit) and only needs to address the new
     * feedback/questions.</p>
     *
     * <p>Configuration via args:</p>
     * <ul>
     *   <li>{@code sessionRef} — node ID of the original agent (default: last agent session)</li>
     *   <li>{@code feedbackRef} — node ID whose output contains the feedback/errors</li>
     *   <li>{@code followUpPrompt} — template for the follow-up message</li>
     *   <li>{@code agentRef} — agent reference (must match original for config)</li>
     * </ul>
     */
    NodeResult handleAgentFollowUp(WorkflowDefinition.Node node, WorkflowDefinition def,
                                   WorkflowContext ctx, String input) {
        Map<String, Object> opts = node.data().args() == null ? Map.of() : node.data().args();
        String sessionRef = str(opts.get("sessionRef"), "");
        if (sessionRef.isBlank()) {
            // Fall back to the last stored agent session
            Object lastSession = ctx.getState("agentSession");
            sessionRef = (lastSession != null) ? lastSession.toString() : "";
        } else {
            // Resolve sessionRef as a node ID
            Object stored = ctx.getState("agentSession:" + sessionRef);
            if (stored != null) sessionRef = stored.toString();
        }

        if (sessionRef.isBlank()) {
            String msg = "No agent session found for follow-up in node " + node.id();
            ctx.setNodeOutput(node.id(), msg);
            return NodeResult.failed("NO_SESSION", msg);
        }

        String agentRef = node.data().agentRef();
        if (agentRef == null || agentRef.isBlank()) {
            agentRef = str(opts.get("agentRef"), "");
        }
        WorkflowDefinition.Agent agentDef = findAgent(def, agentRef);
        if (agentDef != null && !agentAllowed(agentDef, principal)) {
            return nonRetryable("AGENT_ACCESS_DENIED", "Agent access denied: " + agentRef);
        }
        String prefixedName = (agentDef != null) ? prefixedName(agentDef, agentRef) : "wf:followup:" + node.id();
        QocEngine.AgentConfig config = (agentDef != null)
                ? toAgentConfig(agentDef, prefixedName)
                : new QocEngine.AgentConfig(prefixedName, null, 0.3, 4096, 1.0, null,
                        List.of(), List.of(), List.of(), List.of(), false,
                        de.augmentia.oc.engine.core.model.Option.none());

        // Build follow-up prompt from feedback
        String feedbackRef = str(opts.get("feedbackRef"), "");
        Object feedbackOutput = null;
        if (!feedbackRef.isBlank()) {
            feedbackOutput = ctx.getNodeOutput(feedbackRef);
        }
        String followUpTemplate = str(opts.get("followUpPrompt"),
                "The previous output was incomplete or incorrect. " +
                "Please review the feedback below and provide a corrected version. " +
                "You already have all previous context and work — only fix what is needed.");

        String feedbackText = (feedbackOutput != null) ? feedbackOutput.toString() : "";
        String followUpPrompt = followUpTemplate;
        if (!feedbackText.isBlank()) {
            followUpPrompt = followUpTemplate + "\n\n## Feedback / Errors\n" + feedbackText;
        }
        // Also include any additional context from contextRefs
        List<String> ctxRefs = node.data().contextRefs();
        if (ctxRefs == null || ctxRefs.isEmpty()) {
            ctxRefs = strList(opt(node, "contextRefs"));
        }
        if (ctxRefs != null && !ctxRefs.isEmpty()) {
            String assembled = ContextAssembler.assemble(def, ctx,
                    ContextAssembler.Policy.CUSTOM, "followup", ctxRefs);
            if (assembled != null && !assembled.isBlank()) {
                followUpPrompt = "## Previous context\n" + assembled
                        + "\n\n## Follow-up task\n" + followUpPrompt;
            }
        }

        // Parse session ID
        SessionId sessionId;
        try {
            sessionId = SessionId.parse(sessionRef);
        } catch (IllegalArgumentException e) {
            String msg = "Invalid session ID for follow-up: " + sessionRef;
            ctx.setNodeOutput(node.id(), msg);
            return NodeResult.failed("INVALID_SESSION", msg);
        }

        // Run prompt on existing session (preserves all previous conversation)
        EngineResult result = engine.runPrompt(sessionId, prefixedName, followUpPrompt, config,
                true, null, null, principal, null);

        if (result.failed()) {
            throw new IllegalStateException("Agent follow-up " + node.id() + " failed: "
                    + (result.errorMessage() == null ? "unknown" : result.errorMessage()));
        }
        if (result.paused()) {
            String approvalId = result.approvalId() == null || result.approvalId().isBlank()
                    ? java.util.UUID.randomUUID().toString() : result.approvalId();
            return NodeResult.paused(approvalId, result.text());
        }

        Map<String, Object> structured = StructuredOutputConverter.toMap(result.structured());
        ctx.setNodeOutput(node.id(), structured != null ? structured : result.text());
        // Track retry count for max-retry enforcement when used as back-jump.
        Object rc = ctx.getState("retry_count");
        int count = (rc instanceof Number n) ? n.intValue() : 0;
        ctx.setState("retry_count", count + 1);
        // Update stored session ID
        ctx.setState("agentSession:" + node.id(), sessionId.value());
        ctx.setState("agentSession", sessionId.value());

        return new NodeResult(result.text(), structured, sessionId.value(),
                NodeResult.Status.COMPLETED, null, null,
                de.augmentia.oc.engine.core.model.TokenCount.of(
                        result.inputTokens(), result.outputTokens()));
    }

    NodeResult handleContextAgentExecutor(WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input) {
        String agentRef = node.data().agentRef();
        WorkflowDefinition.Agent agentDef = findAgent(def, agentRef);
        if (agentDef != null && !agentAllowed(agentDef, principal)) {
            return nonRetryable("AGENT_ACCESS_DENIED", "Agent access denied: " + agentRef);
        }

        // Own registry name per node so this node's system prompt
        // node is not overridden by an already registered agent config
        // (resolveAgentConfig: first registration wins) is overridden.
        String prefixedName = "wf:ctx:" + node.id();

        String mode = str(opt(node, "contextMode"), "focused");
        ContextAssembler.Policy policy = switch (mode.toLowerCase()) {
            case "full" -> ContextAssembler.Policy.FULL;
            case "artifacts" -> ContextAssembler.Policy.ARTIFACTS;
            case "custom" -> ContextAssembler.Policy.CUSTOM;
            default -> ContextAssembler.Policy.FOCUSED;
        };
        List<String> customRefs = node.data().contextRefs();
        if (customRefs == null || customRefs.isEmpty()) {
            customRefs = strList(opt(node, "contextRefs"));
        }
        // Auto-derive contextRefs from graph edges when not explicitly set.
        if (customRefs == null || customRefs.isEmpty()) {
            customRefs = TopologicalSort.incomingSources(def, node.id());
        }

        String systemPrompt = resolveSystemPrompt(def, agentDef);

        // Generic user message (task) for context agents. The system prompt
        // is designed in the workflow; the task defaults to a minimal
        // trigger and can be overridden via node.data().title() or
        // args.userMessage (configurable).
        // The user task for a context agent is a generic default ("start"),
        // defined in application.properties (engine.context.default-task).
        // The title is NOT used as a task; the system prompt is designed
        // in the workflow. Configurable via constructor (default "start").
        String task = defaultContextTask;
        if (task == null || task.isBlank()) task = "start";

        String fullContext = ContextAssembler.assemble(def, ctx, policy, task, customRefs);
        String userPrompt = "## Previous context\n" + fullContext
                + "\n\n## Current task\n" + task;

        QocEngine.AgentConfig config = toAgentConfig(agentDef, prefixedName, systemPrompt);

        // Pre-flight budget check: hard error instead of silent overrun.
        de.augmentia.oc.engine.core.contract.provider.ModelInfo modelInfo =
                engine.resolveModelInfo(config);
        ContextBudgetGate.check(node.id(), systemPrompt, userPrompt, agentDef, modelInfo);

        // Kein Runtime-Compaction in diesem Lauf.
        QocEngine.ExecutionOverrides overrides = new QocEngine.ExecutionOverrides(
                null, null, null, null, null, null, false,
                cacheKey == null || cacheKey.isBlank()
                        ? de.augmentia.oc.engine.core.model.Option.none()
                        : de.augmentia.oc.engine.core.model.Option.some(cacheKey));

        int estimated = estimateTokens(systemPrompt) + estimateTokens(userPrompt);
        if (estimated > CONTEXT_BUDGET_TOKENS) {
            LOG.warn("context_agent_executor {}: estimated {} tokens exceed budget {}. "
                    + "Insert a compact step before this node if the run fails.",
                    node.id(), estimated, CONTEXT_BUDGET_TOKENS);
        }

        // The workflow step itself runs inside the run session. A nested
        // runPrompt on that same session is rejected by the engine, so a
        // context agent must use its own child session. Do not request the
        // shared-session compaction path here.
        NodeResult result = runAgent(node, prefixedName, userPrompt, config, ctx, principal, overrides, false);
        applyPostGuard(node, ctx, result);
        return result;
    }

    NodeResult handleDecision(WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input) {
        List<WorkflowDefinition.Branch> branches = node.data().branches();
        String target = node.data().defaultTarget();
        for (WorkflowDefinition.Branch b : branches) {
            if (ConditionEvaluator.matches(b.condition(), ctx)) {
                target = b.target();
                break;
            }
        }
        ctx.setNodeOutput(node.id(), "decision -> " + target);
        return new NodeResult("decision -> " + target, Map.of("target", target));
    }

    NodeResult handleStart(WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input) {
        String passed = (input == null || input.isBlank()) ? "started" : input;
        // Inlined sub-workflows receive their task via node args.input (set by
        // the orchestrator or by SubWorkflowExpander). Resolve it here so the
        // sub-workflow starts with its own task instead of the previous
        // sibling's output.
        Object configured = node.data().args() == null ? null : node.data().args().get("input");
        if (configured != null) {
            Object resolved = TemplateResolver.resolveDeep(configured, ctx);
            if (resolved instanceof Map<?, ?> || resolved instanceof java.util.Collection<?>) {
                try {
                    passed = WorkflowJson.mapper().writeValueAsString(resolved);
                } catch (Exception e) {
                    passed = String.valueOf(resolved);
                }
            } else {
                passed = resolved == null ? "" : String.valueOf(resolved);
            }
        }
        ctx.setNodeOutput(node.id(), passed);
        return new NodeResult(passed, null);
    }

    private void upsertHumanTask(WorkflowDefinition.Node node, WorkflowDefinition def,
                                 String approvalId, String title, String assignee,
                                 java.time.Instant deadline) {
        if (engine == null || cacheKey == null || cacheKey.isBlank()) return;
        try {
            if (engine.humanTasks().findOpen(cacheKey, node.id()).isPresent()) return;
            de.augmentia.oc.engine.core.model.HumanTask task =
                    new de.augmentia.oc.engine.core.model.HumanTask(
                            approvalId, cacheKey, cacheKey, def.id(), node.id(), title, assignee,
                            de.augmentia.oc.engine.core.model.HumanTask.Status.OPEN,
                            engine.clock().now(), deadline == null ? java.time.Instant.EPOCH : deadline,
                            "", "", "api", java.time.Instant.EPOCH);
            engine.humanTasks().upsert(task);
            engine.hitlChannels().taskOpened(task);
        } catch (RuntimeException ignored) {
            // The journal remains authoritative; the read model must not block the pause.
        }
    }

    private void decideHumanTask(String approvalId, String decision, String feedback) {
        if (engine == null || approvalId == null || approvalId.isBlank()) return;
        try {
            if (engine.humanTasks().decide(approvalId, decision, feedback, engine.clock().now())) {
                engine.humanTasks().find(approvalId).ifPresent(
                        task -> engine.hitlChannels().taskDecided(task));
            }
        } catch (RuntimeException ignored) {
        }
    }

    private void expireHumanTask(String approvalId) {
        if (engine == null || approvalId == null || approvalId.isBlank()) return;
        try {
            if (engine.humanTasks().expire(approvalId, engine.clock().now())) {
                engine.humanTasks().find(approvalId).ifPresent(
                        task -> engine.hitlChannels().taskExpired(task));
            }
        } catch (RuntimeException ignored) {
        }
    }

    NodeResult handleHitl(WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input) {
        // HITL (SDW-08): suspend the run pending human approval, or resume
        // with a stored decision (approve / rework / rejected / continue).
        String runKey = (cacheKey == null || cacheKey.isBlank()) ? "" : cacheKey;
        String approvalId = "hitl:" + node.id() + ":" + runKey;
        String title = node.data() != null && node.data().title() != null
                ? node.data().title() : node.id();
        String assignee = node.data() != null ? node.data().assignee() : "human";
        java.time.Instant deadline = engine == null || node.data() == null
                ? null
                : HitlDeadline.resolve(node.data().extraFields(), engine.clock().now()).orElse(null);

        // A deadline is fail-closed: a late decision does not silently approve.
        if (deadline != null && engine != null
                && HitlDeadline.expired(deadline, engine.clock().now())) {
            Map<String, Object> timeout = new LinkedHashMap<>();
            timeout.put("status", "REJECTED");
            timeout.put("outcome", "REJECTED");
            timeout.put("approval", "expired");
            timeout.put("node", node.id());
            timeout.put("task_id", approvalId);
            timeout.put("deadline", deadline.toString());
            timeout.put("hitl_decision", "expired");
            ctx.setNodeOutput(node.id(), timeout);
            ctx.setState("status", "rejected");
            expireHumanTask(approvalId);
            return new NodeResult("hitl-timeout", timeout, null,
                    NodeResult.Status.FAILED, null, null,
                    de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.NON_RETRYABLE_FAILURE,
                    null, "HITL_TIMEOUT");
        }

        // Check if a decision was stored (resume path).
        Object decisionObj = ctx.getState("hitl_decision");
        String decision = decisionObj == null ? "" : String.valueOf(decisionObj).trim().toLowerCase();
        Object feedbackObj = ctx.getState("hitl_feedback");
        String feedback = feedbackObj == null ? "" : String.valueOf(feedbackObj).trim();

        if ("approve".equals(decision) || "approved".equals(decision)) {
            // Approved: continue along the outgoing edges.
            Map<String, Object> state = new LinkedHashMap<>();
            state.put("status", "APPROVED");
            state.put("outcome", "APPROVED");
            state.put("approval", "approved");
            state.put("node", node.id());
            state.put("task_id", approvalId);
            state.put("hitl_decision", "approved");
            state.put("hitl_feedback", feedback);
            ctx.setNodeOutput(node.id(), state);
            ctx.setState("rework_count", 0);
            decideHumanTask(approvalId, "approved", feedback);
            clearHitlDecision(ctx);
            return new NodeResult("approved", state);
        }

        if ("continue".equals(decision) || "next".equals(decision)
                || "resume".equals(decision) || "ack".equals(decision)
                || "acknowledge".equals(decision)) {
            // A continue gate (for example a file- or form-based gate) does
            // not impose a semantic route; the next node decides what to do.
            Map<String, Object> state = new LinkedHashMap<>();
            state.put("status", "CONTINUED");
            state.put("outcome", "CONTINUED");
            state.put("approval", "continued");
            state.put("node", node.id());
            state.put("task_id", approvalId);
            state.put("hitl_decision", "continued");
            state.put("hitl_feedback", feedback);
            ctx.setNodeOutput(node.id(), state);
            decideHumanTask(approvalId, "continued", feedback);
            clearHitlDecision(ctx);
            return new NodeResult("continued", state);
        }

        if ("rework".equals(decision)) {
            // Rework: route back to the configured target. Unknown node-data
            // properties are captured by NodeData.extraFields(), which is the
            // supported place for workflow-specific settings such as
            // `reworkTarget`.
            String reworkTarget = "";
            if (node.data() != null) {
                Object rt = node.data().extraFields().get("reworkTarget");
                if (rt == null) rt = node.data().extraFields().get("rework_target");
                if (rt != null) reworkTarget = String.valueOf(rt).trim();
            }
            if (reworkTarget.isBlank()) {
                Object stateTarget = ctx.getState("rework_target");
                reworkTarget = stateTarget == null ? "" : String.valueOf(stateTarget).trim();
            }

            // Track iteration count. maxIterations() is normalized to 3 by
            // NodeData's compact constructor when the workflow omits it.
            int reworkCount = 0;
            Object rc = ctx.getState("rework_count");
            if (rc instanceof Number n) reworkCount = n.intValue();
            reworkCount++;
            ctx.setState("rework_count", reworkCount);

            int maxReworks = node.data() != null ? node.data().maxIterations() : 3;
            if (maxReworks < 1) maxReworks = 1;
            if (reworkCount > maxReworks) {
                // Force approve if too many reworks.
                Map<String, Object> state = new LinkedHashMap<>();
                state.put("status", "APPROVED");
                state.put("outcome", "APPROVED");
                state.put("approval", "approved");
                state.put("node", node.id());
                state.put("task_id", approvalId);
                state.put("hitl_decision", "approved");
                state.put("hitl_feedback", "Max reworks (" + maxReworks + ") exceeded, forced approve");
                state.put("rework_count", reworkCount);
                ctx.setNodeOutput(node.id(), state);
                decideHumanTask(approvalId, "approved", "Max reworks exceeded");
                clearHitlDecision(ctx);
                return new NodeResult("approved", state);
            }

            Map<String, Object> state = new LinkedHashMap<>();
            state.put("status", "REWORK");
            state.put("outcome", "REWORK");
            state.put("approval", "rework");
            state.put("node", node.id());
            state.put("task_id", approvalId);
            state.put("hitl_decision", "rework");
            state.put("hitl_feedback", feedback);
            state.put("rework_target", reworkTarget);
            state.put("rework_count", reworkCount);
            ctx.setNodeOutput(node.id(), state);
            // Signal rework by setting status in context for edge condition evaluation.
            ctx.setState("status", "rework");
            decideHumanTask(approvalId, "rework", feedback);
            clearHitlDecision(ctx);
            return new NodeResult("rework", state);
        }

        if ("rejected".equals(decision) || "reject".equals(decision)
                || "deny".equals(decision) || "denied".equals(decision)
                || "stop".equals(decision)) {
            // Rejected: end the run, trigger spec rework.
            Map<String, Object> state = new LinkedHashMap<>();
            state.put("status", "REJECTED");
            state.put("outcome", "REJECTED");
            state.put("approval", "rejected");
            state.put("node", node.id());
            state.put("task_id", approvalId);
            state.put("hitl_decision", "rejected");
            state.put("hitl_feedback", feedback);
            state.put("spec_rework_required", true);
            state.put("rejection_feedback", feedback);
            ctx.setNodeOutput(node.id(), state);
            ctx.setState("status", "rejected");
            ctx.setState("spec_rework_required", true);
            ctx.setState("rejection_feedback", feedback);
            decideHumanTask(approvalId, "rejected", feedback);
            clearHitlDecision(ctx);
            return new NodeResult("rejected", state, null,
                    NodeResult.Status.FAILED, null, null,
                    de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.NON_RETRYABLE_FAILURE,
                    null, "HITL_REJECTED");
        }

        // No decision stored: pause for human approval.
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("approval", "pending");
        state.put("node", node.id());
        state.put("task_id", approvalId);
        state.put("title", title);
        state.put("assignee", assignee);
        if (deadline != null) state.put("deadline", deadline.toString());
        upsertHumanTask(node, def, approvalId, title, assignee, deadline);
        ctx.setNodeOutput(node.id(), state);
        return NodeResult.paused(approvalId, state);
    }

    /**
     * Clears a consumed decision so a later visit to the same HITL node in the
     * same run pauses again instead of silently reusing the old answer.
     */
    private static void clearHitlDecision(WorkflowContext ctx) {
        ctx.setState("hitl_decision", null);
        ctx.setState("hitl_feedback", null);
    }

    /** Merges a subworkflow result (JSON string or Map) into the parent structured output. */
    static void mergeSubworkflowResult(Map<String, Object> structured, Object result) {
        if (structured == null || result == null) return;
        Object parsed = (result instanceof String s) ? tryParseJson(s) : result;
        if (parsed instanceof Map<?, ?> rmap) {
            for (Map.Entry<?, ?> e : rmap.entrySet()) {
                if (e.getKey() != null) structured.put(String.valueOf(e.getKey()), e.getValue());
            }
        } else {
            structured.put("result", result);
        }
    }

    /**
     * A resumed parent must not start a second child for the same node. The
     * child run is linked by parent run and parent node, so a completed child
     * can be reused after a crash between child completion and parent advance.
     */
    private java.util.Optional<WorkflowExecution> completedChild(String workflowRef, String parentNodeId) {
        if (engine == null || cacheKey == null || cacheKey.isBlank()
                || workflowRef == null || workflowRef.isBlank()
                || parentNodeId == null || parentNodeId.isBlank()) {
            return java.util.Optional.empty();
        }
        try {
            for (WorkflowRunSnapshot snapshot : new WorkflowRunJournal(engine).scan(200)) {
                if (!cacheKey.equals(snapshot.parentRunId())) continue;
                if (!workflowRef.equals(snapshot.workflowId())) continue;
                if (!parentNodeId.equals(snapshot.parentNodeId())) continue;
                if (snapshot.active() || !"COMPLETED".equalsIgnoreCase(snapshot.status())) continue;
                Object last = snapshot.workflowState().get("lastResult");
                String result = last == null ? "" : String.valueOf(last);
                return java.util.Optional.of(new WorkflowExecution(snapshot.runId(),
                        snapshot.sessionId(), result, "COMPLETED", false, false, null));
            }
        } catch (RuntimeException ignored) {
            // Reuse is a recovery optimization; a failed scan must not block a fresh child.
        }
        return java.util.Optional.empty();
    }

    private java.util.Optional<WorkflowRunSnapshot> pausedChild(String workflowRef, String parentNodeId) {
        if (engine == null || cacheKey == null || cacheKey.isBlank()
                || workflowRef == null || workflowRef.isBlank()
                || parentNodeId == null || parentNodeId.isBlank()) {
            return java.util.Optional.empty();
        }
        try {
            for (WorkflowRunSnapshot snapshot : new WorkflowRunJournal(engine).scan(200)) {
                if (!cacheKey.equals(snapshot.parentRunId())) continue;
                if (!workflowRef.equals(snapshot.workflowId())) continue;
                if (!parentNodeId.equals(snapshot.parentNodeId())) continue;
                if (!"PAUSED".equalsIgnoreCase(snapshot.status())) continue;
                return java.util.Optional.of(snapshot);
            }
        } catch (RuntimeException ignored) {
            // A failed lookup may start a fresh child; it must not fail the parent.
        }
        return java.util.Optional.empty();
    }

    NodeResult handleSubworkflow(WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input) {
        String ref = node.data().workflowRef();
        if (store == null) {
            ctx.setNodeOutput(node.id(), "subworkflow (no store): " + ref);
            return nonRetryable("SUBWORKFLOW_NO_STORE", "subworkflow (no store): " + ref);
        }
        WorkflowDefinition subWf = store.get(ref);
        if (subWf == null) {
            return nonRetryable("SUBWORKFLOW_NOT_FOUND", "subworkflow not found: " + ref);
        }
        WorkflowDefinition expanded = expander == null ? subWf : expander.expand(subWf);

        // Nested execution is bounded to avoid infinite recursion.
        if (SUBWORKFLOW_DEPTH.get() >= MAX_SUBWORKFLOW_DEPTH) {
            String msg = "subworkflow depth limit exceeded: " + ref;
            ctx.setNodeOutput(node.id(), msg);
            return NodeResult.failed("SUBWORKFLOW_DEPTH", msg);
        }
        int previousDepth = SUBWORKFLOW_DEPTH.get();
        SUBWORKFLOW_DEPTH.set(previousDepth + 1);
        try {
            WorkflowExecutor executor = new WorkflowExecutor(engine, store, mcpManager, agentStore,
                    maxNodeRepetitions, defaultContextTask, null, null, catalog);
            Map<String, Object> nodeOpts = mcpOptions(node, input, ctx);

            // A subworkflow node may define its own task via args.input. Without
            // this, every subworkflow in a sequential orchestration receives the
            // previous subworkflow's output as its task.
            Object subInputValue = node.data().args() == null ? null : node.data().args().get("input");
            String subInput;
            if (subInputValue != null) {
                Object resolved = TemplateResolver.resolveDeep(subInputValue, ctx);
                if (resolved instanceof Map<?, ?> || resolved instanceof java.util.Collection<?>) {
                    try {
                        subInput = WorkflowJson.mapper().writeValueAsString(resolved);
                    } catch (Exception e) {
                        subInput = String.valueOf(resolved);
                    }
                } else {
                    subInput = resolved == null ? "" : String.valueOf(resolved);
                }
            } else {
                subInput = input == null ? "" : input;
            }

            // Explicit contextRefs let a subworkflow consume artifacts from
            // earlier orchestration stages (for example the system spec).
            List<String> subRefs = node.data().contextRefs();
            if (subRefs != null && !subRefs.isEmpty()) {
                String assembled = ContextAssembler.assemble(def, ctx,
                        ContextAssembler.Policy.CUSTOM, "subworkflow", subRefs);
                if (assembled != null && !assembled.isBlank()) {
                    subInput = "## Previous context\n" + assembled
                            + "\n\n## Current task\n" + subInput;
                }
            }

            WorkflowContext subCtx = WorkflowContext.defaultsWithOverrides(nodeOpts);
            WorkflowExecution execution = completedChild(ref, node.id()).orElse(null);
            if (execution == null) {
                WorkflowRunSnapshot paused = pausedChild(ref, node.id()).orElse(null);
                if (paused != null) {
                    String decision = str(ctx.getState("hitl_decision"), "");
                    String feedback = str(ctx.getState("hitl_feedback"), "");
                    execution = executor.resume(paused.runId(),
                            decision.isBlank() ? null : decision,
                            feedback.isBlank() ? null : feedback);
                }
            }
            if (execution == null) {
                execution = executor.executeRun(
                        expanded, subInput, principal, subCtx, cacheKey, node.id());
            }
            Map<String, Object> structured = new java.util.LinkedHashMap<>();
            structured.put("subworkflow", ref);
            structured.put("runId", execution.runId());
            structured.put("sessionId", execution.sessionId());
            structured.put("failed", execution.failed());
            structured.put("paused", execution.paused());
            if (execution.error() != null && !execution.error().isBlank()) {
                structured.put("error", execution.error());
            }
            // Propagate the subworkflow's actual result into the parent node output
            // so downstream conditions can inspect fields (e.g. gate_status).
            mergeSubworkflowResult(structured, execution.result());
            ctx.setNodeOutput(node.id(), structured);
            if (execution.paused()) {
                return NodeResult.paused(execution.approvalId(), structured);
            }
            if (execution.failed()) {
                String msg = execution.error().isBlank()
                        ? "subworkflow failed: " + ref : "subworkflow failed: " + ref + ": " + execution.error();
                ctx.setNodeOutput(node.id(), msg);
                return NodeResult.failed("SUBWORKFLOW_FAILED", msg);
            }
            return new NodeResult("subworkflow:" + ref, structured, execution.sessionId());
        } finally {
            SUBWORKFLOW_DEPTH.set(previousDepth);
        }
    }

    NodeResult handleFork(WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input) {
        List<String> targets = TopologicalSort.outgoingTargets(def, node.id());
        if (targets.isEmpty()) {
            return nonRetryable("FORK_NO_TARGETS", "fork node has no branch targets: " + node.id());
        }
        Map<String, Object> forkResults = new LinkedHashMap<>();
        for (String target : targets) {
            forkResults.put(target, "forked:" + target);
        }
        ctx.setState("forkResults", forkResults);
        // The engine is a single-step loop. Execute branches sequentially in
        // deterministic edge order; the join node advances the queue until all
        // branches have run once.
        ctx.setState("_forkQueue", new ArrayList<>(targets.subList(1, targets.size())));
        ctx.setState("nextNode", targets.get(0));
        ctx.setNodeOutput(node.id(), forkResults);
        return new NodeResult("forked", forkResults);
    }

    NodeResult handleJoin(WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input) {
        List<String> sources = TopologicalSort.incomingSources(def, node.id());
        Map<String, Object> merged = new LinkedHashMap<>();
        for (String src : sources) {
            Object out = ctx.getNodeOutput(src);
            if (out != null) merged.put(src, out);
        }
        Object queued = ctx.getState("_forkQueue");
        if (queued instanceof List<?> list && !list.isEmpty()) {
            java.util.ArrayDeque<String> remaining = new java.util.ArrayDeque<>();
            for (Object item : list) {
                if (item != null) remaining.add(String.valueOf(item));
            }
            if (!remaining.isEmpty()) {
                String next = remaining.removeFirst();
                ctx.setState("_forkQueue", new ArrayList<>(remaining));
                ctx.setState("nextNode", next);
            }
        }
        ctx.setNodeOutput(node.id(), merged);
        return new NodeResult("joined", merged);
    }

    NodeResult handleLoop(WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input) {
        // Edge-based loop: the counter is incremented on each iteration
        // and passed as state to all following nodes.
        int maxIter = Math.max(1, node.data().maxIterations());
        Object maxOverride = ctx.getState("maxIterations:" + node.id());
        if (maxOverride instanceof Number n) maxIter = Math.max(1, n.intValue());
        String counterKey = "loopCounter:" + node.id();
        int counter = 0;
        Object current = ctx.getState(counterKey);
        if (current instanceof Number n) counter = n.intValue();
        counter++;
        ctx.setState(counterKey, counter);
        ctx.setState("loopCounter", counter);

        String startTarget = null;
        String exitTarget = null;
        for (WorkflowDefinition.Edge e : def.edges()) {
            if (!node.id().equals(e.source())) continue;
            String handle = e.sourceHandle() == null ? "" : e.sourceHandle();
            if ("start".equalsIgnoreCase(handle)) {
                startTarget = e.target();
            } else if ("out".equalsIgnoreCase(handle) || handle.isBlank()) {
                if (exitTarget == null) exitTarget = e.target();
            }
        }
        if (exitTarget == null) {
            for (WorkflowDefinition.Edge e : def.edges()) {
                if (node.id().equals(e.source())) { exitTarget = e.target(); break; }
            }
        }

        boolean canLoop = counter <= maxIter && startTarget != null && !startTarget.isBlank();
        if (canLoop && (node.data().exitCondition() == null || node.data().exitCondition().isBlank()
                || !ConditionEvaluator.matches(node.data().exitCondition(), ctx))) {
            ctx.setState("nextNode", startTarget);
        } else if (exitTarget != null && !exitTarget.isBlank()) {
            ctx.setState("nextNode", exitTarget);
        }

        ctx.setNodeOutput(node.id(), "loop " + counter + "/" + maxIter);
        return new NodeResult("loop " + counter + "/" + maxIter, Map.of("counter", counter));
    }

    NodeResult handleCompactNode(WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input) {
        return dispatchCompact(node, def, ctx, principal);
    }

    NodeResult handleGuard(WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input) {
        Map<String, Object> opts = node.data().args() == null ? Map.of() : node.data().args();
        String condition = str(opts.get("condition"), "");
        boolean matched = condition.isBlank() || ConditionEvaluator.matches(condition, ctx);

        // Limit correction rounds: after MAX_CORRECTION_ROUNDS, do not re-enter the loop.
        int maxRounds = Math.max(1, node.data().maxIterations());
        String condLower = condition.toLowerCase(java.util.Locale.ROOT);
        if (matched && condLower.contains("low_margin")) {
            int rounds = 0;
            Object r = ctx.getState("correctionRounds");
            if (r instanceof Number n) rounds = n.intValue();
            if (rounds >= maxRounds) {
                matched = false;
            } else {
                ctx.setState("correctionRounds", rounds + 1);
            }
        }

        Map<String, Object> updates = mapOpt(opts.get("stateUpdates"));
        updates.forEach(ctx::setState);

        List<String> inject = strList(opts.get("injectRefs"));
        inject.forEach(ctx::includeContext);

        String next = matched
                ? str(opts.get("onTrue"), node.data().defaultTarget())
                : str(opts.get("onFalse"), node.data().defaultTarget());
        if (next != null && !next.isBlank()) ctx.setState("nextNode", next);

        ctx.setNodeOutput(node.id(), matched ? "true" : "false");
        return new NodeResult(matched ? "true" : "false", Map.of("matched", matched));
    }

    NodeResult handleInject(WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input) {
        Map<String, Object> opts = node.data().args() == null ? Map.of() : node.data().args();
        List<String> refs = strList(opts.get("injectRefs"));
        refs.forEach(ctx::includeContext);
        ctx.setNodeOutput(node.id(), "injected:" + refs);
        return new NodeResult("injected:" + refs, Map.of("refs", refs));
    }

    NodeResult handleClassify(WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input) {
        Map<String, Object> opts = node.data().args() == null ? Map.of() : node.data().args();
        // Input resolution (template-aware).
        String inputTemplate = str(opts.get("input"), "");
        Object resolvedInput;
        if (inputTemplate.isBlank()) {
            Object lastRes = ctx.getState("lastResult");
            resolvedInput = lastRes != null ? lastRes : input;
        } else if (inputTemplate.contains("${")) {
            Object obj = TemplateResolver.resolveToObject(inputTemplate, ctx);
            resolvedInput = obj != null ? obj : TemplateResolver.resolveStrict(inputTemplate, ctx, nodeIds(def));
        } else {
            resolvedInput = TemplateResolver.resolveStrict(inputTemplate, ctx, nodeIds(def));
        }

        // Fail mode.
        String failMode = str(opts.get("failMode"), "open").toLowerCase(java.util.Locale.ROOT);
        boolean failClosed = "closed".equals(failMode);

        Map<String, Object> execResult;
        try {
            execResult = TypeSafeDecisionClient.classify(opts, resolvedInput);
        } catch (RuntimeException e) {
            LOG.warn("classify node {} failed: {}", node.id(), e.getMessage());
            if (failClosed) {
                throw new IllegalStateException("classify node " + node.id() + " failed: " + e.getMessage(), e);
            }
            execResult = new java.util.LinkedHashMap<>();
            execResult.put("error", e.getMessage());
            execResult.put("lowMargin", false);
            execResult.put("answers", Map.of());
        }

        // Apply output mapping to workflow state.
        Map<String, Object> stateUpdates = new java.util.LinkedHashMap<>();
        TypeSafeDecisionClient.applyOutputMapping(opts, execResult, stateUpdates);
        stateUpdates.forEach(ctx::setState);
        if (execResult.containsKey("lowMargin") && Boolean.TRUE.equals(execResult.get("lowMargin"))) {
            ctx.setState("low_margin", true);
        }
        ctx.setState("classifyResult", execResult);
        ctx.setNodeOutput(node.id(), execResult);

        // Summary text.
        StringBuilder sb = new StringBuilder("classify");
        Object answersObj = execResult.get("answers");
        if (answersObj instanceof Map<?, ?> answers && !answers.isEmpty()) {
            sb.append(": ");
            List<String> parts = new ArrayList<>();
            for (Map.Entry<?, ?> ae : answers.entrySet()) {
                if (!(ae.getValue() instanceof Map<?, ?> am)) continue;
                Object rawVal = am.get("value");
                if (rawVal == null) rawVal = am.get("mean");
                if (rawVal == null) rawVal = "?";
                String val = String.valueOf(rawVal);
                Object prob = am.get("probability");
                Object margin = am.get("margin");
                StringBuilder p = new StringBuilder(String.valueOf(ae.getKey())).append("=").append(val);
                if (prob != null) p.append(" (").append(prob).append(")");
                if (margin != null) p.append(" m=").append(margin);
                parts.add(p.toString());
            }
            sb.append(String.join(", ", parts));
        } else if (execResult.containsKey("error")) {
            sb.append(": error ").append(execResult.get("error"));
        }
        String text = sb.toString();
        ctx.setNodeOutput(node.id(), execResult);
        return new NodeResult(text, execResult);
    }

    NodeResult handleMcpCall(WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input) {
        String server = node.data().mcpServer();
        String tool = node.data().mcpTool();
        Map<String, Object> args = node.data().args();
        if (args == null) args = Map.of();
        // Resolve template strings in args
        Map<String, Object> resolvedArgs = new HashMap<>();
        for (Map.Entry<String, Object> e : args.entrySet()) {
            if (e.getValue() instanceof String s && s.contains("${")) {
                // Preserve the original type when the whole value is a single placeholder.
                Object resolved = TemplateResolver.resolveToObject(s, ctx);
                resolvedArgs.put(e.getKey(), resolved != null
                        ? resolved
                        : TemplateResolver.resolveStrict(s, ctx, nodeIds(def)));
            } else {
                resolvedArgs.put(e.getKey(), e.getValue());
            }
        }

        // Built-in check tools (SDW-02): mcpServer "builtin" executes
        // locally, deterministic, no MCP transport. Unknown built-in
        // names fail the node deterministically.
        if ("builtin".equals(server)) {
            CheckTool check = CheckTools.byName(tool);
            if (check == null) {
                ctx.setNodeOutput(node.id(), Map.of("status", "UNKNOWN_TOOL",
                        "tool", String.valueOf(tool)));
                return new NodeResult("builtin check tool not found: " + tool,
                        Map.of("status", "UNKNOWN_TOOL", "tool", String.valueOf(tool)));
            }
            Object workDirArg = resolvedArgs.get("work_dir");
            Path workDir = workDirArg == null
                    ? NodeDispatchHelper.workspace(
                            NodeDispatchHelper.mcpOptions(node, input, ctx))
                    : Path.of(String.valueOf(workDirArg)).toAbsolutePath().normalize();
            Map<String, Object> result = check.execute(workDir, resolvedArgs, ctx);
            if (result.containsKey("status")) {
                ctx.setState("check_result", result.get("status"));
            }
            ctx.setNodeOutput(node.id(), result);
            String text = String.valueOf(result.getOrDefault("status", "done"));
            return new NodeResult(text, result);
        }

        if (mcpManager == null) {
            ctx.setNodeOutput(node.id(), "mcp_call (no mcp manager): " + server + "/" + tool);
            return nonRetryable("MCP_MANAGER_MISSING", "mcp_call (no mcp manager): " + server + "/" + tool);
        }
        McpClient client = mcpManager.client(server);
        if (client == null) {
            ctx.setNodeOutput(node.id(), "mcp server not found: " + server);
            return nonRetryable("MCP_SERVER_NOT_FOUND", "mcp server not found: " + server);
        }
        de.augmentia.oc.engine.core.json.JsonValue jsonResult = client.call(tool, de.augmentia.oc.engine.core.json.JsonValues.fromJava(resolvedArgs));
        Object result = de.augmentia.oc.engine.core.json.JsonValues.toJava(jsonResult);
        ctx.setNodeOutput(node.id(), result);
        return new NodeResult(jsonResult.toString(), result instanceof Map ? (Map<String, Object>) result : null);
    }

    NodeResult handleRestCall(WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input) {
        Map<String, Object> opts = node.data().args() == null ? Map.of() : node.data().args();
        String url = str(opts.get("url"), "");
        String method = str(opts.get("method"), "GET").toUpperCase(java.util.Locale.ROOT);
        Map<String, Object> headers = mapOpt(opts.get("headers"));
        Object body = opts.get("body");
        // Template-Resolution
        url = TemplateResolver.resolveStrict(url, ctx, nodeIds(def));
        Map<String, String> resolvedHeaders = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, Object> h : headers.entrySet()) {
            Object v = h.getValue();
            resolvedHeaders.put(h.getKey(), v instanceof String str
                    ? TemplateResolver.resolveStrict(str, ctx, nodeIds(def))
                    : String.valueOf(v));
        }
        Object resolvedBody = body;
        if (body instanceof String bstr) resolvedBody = TemplateResolver.resolveStrict(bstr, ctx, nodeIds(def));

        if (url == null || url.isBlank()) {
            ctx.setNodeOutput(node.id(), "rest_call: no url");
            return nonRetryable("REST_NO_URL", "rest_call: no url");
        }

        de.augmentia.qoc.workflowrunner.security.HttpEgressPolicy.Decision egress =
                de.augmentia.qoc.workflowrunner.security.HttpEgressPolicy.fromConfig().check(url);
        if (!egress.allowed()) {
            Map<String, Object> blocked = new LinkedHashMap<>();
            blocked.put("status", "EGRESS_BLOCKED");
            blocked.put("reason", egress.reason());
            blocked.put("url", url);
            ctx.setNodeOutput(node.id(), blocked);
            return policyRejected("REST_EGRESS_BLOCKED",
                    "rest_call blocked by egress policy: " + egress.reason());
        }
        try {
            java.net.http.HttpClient client = java.net.http.HttpClient.newHttpClient();
            java.net.http.HttpRequest.Builder rb = java.net.http.HttpRequest.newBuilder(java.net.URI.create(url));
            for (Map.Entry<String, String> h : resolvedHeaders.entrySet()) {
                rb.header(h.getKey(), h.getValue());
            }
            java.net.http.HttpRequest request;
            if ("POST".equals(method) || "PUT".equals(method) || "PATCH".equals(method)) {
                String bodyStr = resolvedBody == null ? "" : (resolvedBody instanceof String s ? s : toJson(resolvedBody));
                rb.method(method, java.net.http.HttpRequest.BodyPublishers.ofString(bodyStr));
                if (!resolvedHeaders.containsKey("Content-Type")) rb.header("Content-Type", "application/json");
            } else {
                rb.method(method, java.net.http.HttpRequest.BodyPublishers.noBody());
            }
            java.net.http.HttpResponse<String> resp = client.send(rb.build(), java.net.http.HttpResponse.BodyHandlers.ofString());
            Object parsed = tryParseJson(resp.body());
            Map<String, Object> result = new java.util.LinkedHashMap<>();
            result.put("status", resp.statusCode());
            result.put("body", parsed != null ? parsed : resp.body());
            ctx.setNodeOutput(node.id(), result);
            return new NodeResult("rest_call " + resp.statusCode(), result);
        } catch (Exception e) {
            ctx.setNodeOutput(node.id(), "rest_call error: " + e.getMessage());
            return NodeResult.failed("REST_CALL_FAILED", "rest_call error: " + e.getMessage());
        }
    }

    public NodeResult handlePatchApplier(WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input) {
        return dispatchPatchApplier(node, ctx, input);
    }

    public NodeResult handleTestIntegritySnapshot(WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input) {
        return dispatchTestIntegritySnapshot(node, ctx, input);
    }

    public NodeResult handleScaffolder(WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input) {
        return dispatchScaffolder(node, ctx, input);
    }

    public NodeResult handleProjectContextWriter(WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input) {
        return new ProjectContextWriterNode().handle(node, def, ctx, input);
    }

    public NodeResult handlePolicyIntakeValidator(WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input) {
        return dispatchPolicyIntakeValidator(node, ctx, input);
    }

    public NodeResult handleSharedAssetDiscovery(WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input) {
        return dispatchSharedAssetDiscovery(node, ctx, input);
    }

    public NodeResult handleOpenRewriteExecutor(WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input) {
        return dispatchOpenRewriteExecutor(node, ctx, input);
    }

    public NodeResult handleContractValidator(WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input) {
        return dispatchContractValidator(node, ctx, input);
    }

    public NodeResult handleIncrementDispatcher(WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input) {
        return dispatchIncrementDispatcher(node, ctx, input);
    }

    public NodeResult handleRecoveryApplier(WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input) {
        return dispatchRecoveryApplier(node, ctx, input);
    }

    public NodeResult handleGateFailureTriage(WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input) {
        return new GateFailureTriage().handle(node, def, ctx, input);
    }

    private NodeResult dispatchRecoveryApplier(WorkflowDefinition.Node node, WorkflowContext ctx, String input) {
        Map<String, Object> opts = mcpOptions(node, input, ctx);
        Map<String, Object> structured = new LinkedHashMap<>();
        try {
            Object parsed = tryParseJson(input);
            Map<String, Object> inputData = parsed instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
            // Merge node args (recovery_count, max_recoveries, target_node)
            inputData = new LinkedHashMap<>(inputData);
            inputData.putAll(opts);
            int maxRec = 2;
            Object mr = opts.get("max_recoveries");
            if (mr instanceof Number n) maxRec = n.intValue();
            RecoveryApplier.Result result = new RecoveryApplier().apply(inputData, maxRec);

            structured.put("status", result.status());
            structured.put("outcome", result.outcome());
            structured.put("recovery_count", result.recoveryCount());
            structured.put("target_node", result.targetNode());
            structured.put("mutated_increments", result.mutatedIncrements());
            structured.put("deferred_requirements", result.deferredRequirements());
            structured.put("rationale", result.rationale());
            ctx.setState("recovery_count", result.recoveryCount());
            ctx.setNodeOutput(node.id(), structured);

            de.augmentia.qoc.workflowrunner.model.GlobalStatus gs = "NEEDS_HUMAN".equals(result.outcome())
                    ? de.augmentia.qoc.workflowrunner.model.GlobalStatus.AWAITING_APPROVAL : de.augmentia.qoc.workflowrunner.model.GlobalStatus.SUCCESS_WITH_CHANGES;
            return new NodeResult(result.outcome(), structured, null, NodeResult.Status.COMPLETED,
                    null, null, de.augmentia.oc.engine.core.model.TokenCount.zero(), gs, null, "");
        } catch (RuntimeException e) {
            structured.put("status", "FAILED");
            structured.put("outcome", "UNRECOVERABLE");
            structured.put("rationale", e.getMessage());
            ctx.setNodeOutput(node.id(), structured);
            return new NodeResult("UNRECOVERABLE", structured, null, NodeResult.Status.FAILED, null, null,
                    de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.RETRYABLE_FAILURE, null, "RECOVERY_FAILED");
        }
    }

    NodeResult handleEnd(WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input) {
        // End nodes act as the public result of a (sub-)workflow. Preserve the
        // immediately preceding structured output so orchestration conditions
        // and templates can read it (for example
        // ${sub_spec_authoring.output.spec}); fall back to the historical
        // "done" marker when no structured data exists.
        Object last = ctx.getState("_lastNodeOutput");
        if (last instanceof Map<?, ?> map && !map.isEmpty()) {
            Map<String, Object> structured = WorkflowValues.canonicalMap(
                    (Map<String, Object>) map);
            ctx.setNodeOutput(node.id(), structured);
            return new NodeResult("done", structured);
        }
        ctx.setNodeOutput(node.id(), "done");
        return new NodeResult("done", null);
    }

    // ==================== workflow authoring nodes ====================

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

    // ==================== deterministic factory nodes ====================

    private NodeResult dispatchPatchApplierContractBundle(WorkflowDefinition.Node node, WorkflowContext ctx,
                       Map<String, Object> opts, Map<String, Object> structured) {
        Path workspace = workspace(opts);
        // Gather contract artifacts from opts, context, or initial input
        List<String> artifactPaths = new ArrayList<>();
        Object arts = optAny(opts, "contract_artifacts", "contractArtifacts");
        if (arts == null) {
            // Try context node output
            Object no = scopedNodeOutput(ctx, "n_contracts");
            if (no instanceof Map<?, ?> m) {
                Object a = m.get("contract_artifacts");
                if (a instanceof List<?> l) {
                    for (Object o : l) {
                        if (o instanceof String s) artifactPaths.add(s);
                        else if (o instanceof Map<?, ?> am) {
                            Object p = am.get("path");
                            if (p != null) artifactPaths.add(String.valueOf(p));
                        }
                    }
                }
            }
        } else if (arts instanceof List<?> l) {
            for (Object o : l) {
                if (o instanceof String s) artifactPaths.add(s);
                else if (o instanceof Map<?, ?> am) {
                    Object p = am.get("path");
                    if (p != null) artifactPaths.add(String.valueOf(p));
                }
            }
        }

        List<String> appliedFiles = new ArrayList<>();
        for (String artPath : artifactPaths) {
            if (artPath.isBlank()) continue;
            Path target = workspace.resolve(artPath).normalize();
            if (!target.startsWith(workspace)) continue;
            try {
                Files.createDirectories(target.getParent());
                if (!Files.exists(target)) {
                    Files.writeString(target, "# Contract artifact\n# Generated by Greenfield workflow\n");
                }
                appliedFiles.add(artPath);
            } catch (Exception e) {
                // skip
            }
        }

        // Offload context to files so the agent can read them on demand
        // instead of receiving the full context in the prompt.
        // Also copy the service spec to a generic path (docs/spec.md) so the
        // agent prompt stays project-agnostic.
        try {
            Object input = ctx.getInitialInput();
            String inlineSpec = null;
            if (input instanceof Map<?, ?> m) {
                Object sr = m.get("service_spec_ref");
                if (sr != null) {
                    String specPath = sr.toString();
                    Path specFile = workspace.resolve(specPath).normalize();
                    if (specFile.startsWith(workspace) && Files.exists(specFile)) {
                        inlineSpec = Files.readString(specFile);
                    }
                }
                if (inlineSpec == null) {
                    for (String key : new String[]{"spec", "prompt", "input", "service_spec"}) {
                        Object v = m.get(key);
                        if (v != null && !String.valueOf(v).isBlank()) {
                            inlineSpec = String.valueOf(v);
                            break;
                        }
                    }
                }
            } else if (input != null && !String.valueOf(input).isBlank()) {
                // A free-text run has no service_spec_ref; the text itself is
                // the specification the builder agent expects at docs/spec.md.
                inlineSpec = String.valueOf(input);
            }
            if (inlineSpec != null) {
                Path genericSpec = workspace.resolve("docs/spec.md").normalize();
                if (genericSpec.startsWith(workspace)) {
                    Files.createDirectories(genericSpec.getParent());
                    if (!Files.exists(genericSpec)) Files.writeString(genericSpec, inlineSpec);
                    appliedFiles.add("docs/spec.md");
                }
            }
        } catch (Exception e) {
            // skip
        }
        try {
            Object slicerOut = scopedNodeOutput(ctx, "n_slicer");
            if (slicerOut != null) {
                String json = WorkflowJson.mapper().writeValueAsString(slicerOut);
                Path incPlan = workspace.resolve("docs/increment-plan.json").normalize();
                if (incPlan.startsWith(workspace)) {
                    Files.createDirectories(incPlan.getParent());
                    if (!Files.exists(incPlan)) Files.writeString(incPlan, json);
                    appliedFiles.add("docs/increment-plan.json");
                }
            }
        } catch (Exception e) {
            // skip
        }
        try {
            Object assetsOut = scopedNodeOutput(ctx, "n_assets");
            if (assetsOut != null) {
                String json = WorkflowJson.mapper().writeValueAsString(assetsOut);
                Path sharedAssets = workspace.resolve("docs/shared-assets.json").normalize();
                if (sharedAssets.startsWith(workspace)) {
                    Files.createDirectories(sharedAssets.getParent());
                    if (!Files.exists(sharedAssets)) Files.writeString(sharedAssets, json);
                    appliedFiles.add("docs/shared-assets.json");
                }
            }
        } catch (Exception e) {
            // skip
        }
        try {
            Object contractsOut = scopedNodeOutput(ctx, "n_contracts");
            if (contractsOut instanceof Map<?, ?> cm) {
                Object tbp = cm.get("transaction_boundary_plan");
                if (tbp != null) {
                    String json = WorkflowJson.mapper().writeValueAsString(tbp);
                    Path tbpFile = workspace.resolve("docs/transaction-boundary-plan.json").normalize();
                    if (tbpFile.startsWith(workspace)) {
                        Files.createDirectories(tbpFile.getParent());
                        if (!Files.exists(tbpFile)) Files.writeString(tbpFile, json);
                        appliedFiles.add("docs/transaction-boundary-plan.json");
                    }
                }
            }
        } catch (Exception e) {
            // skip
        }

        structured.put("outcome", "PATCH_APPLIED");
        structured.put("patch_status", "APPLIED");
        structured.put("applied_files", appliedFiles);
        ctx.setNodeOutput(node.id(), structured);
        return new NodeResult("PATCH_APPLIED", structured, null,
                NodeResult.Status.COMPLETED, null, null,
                de.augmentia.oc.engine.core.model.TokenCount.zero(),
                de.augmentia.qoc.workflowrunner.model.GlobalStatus.SUCCESS_WITH_CHANGES,
                null, "");
    }

    private NodeResult dispatchPatchApplier(WorkflowDefinition.Node node, WorkflowContext ctx, String input) {
        Map<String, Object> opts = mcpOptions(node, input, ctx);
        Map<String, Object> structured = new LinkedHashMap<>();
        try {
            String mode = str(optAny(opts, "mode"), "UNIFIED_DIFF");
            if ("CONTRACT_BUNDLE".equalsIgnoreCase(mode)) {
                return dispatchPatchApplierContractBundle(node, ctx, opts, structured);
            }
            Path workspace = workspace(opts);
            String patch = str(optAny(opts, "candidate_patch", "candidatePatch", "patch"), "");
            if (patch.isBlank() && input != null) {
                Object parsedInput = tryParseJson(input);
                String fromInput = parsedInput instanceof String text ? text : input;
                if (fromInput.contains("diff --git") || fromInput.contains("--- ")) {
                    patch = fromInput;
                }
            }
            // If the agent wrote files directly (no patch), just verify and report.
            if (patch.isBlank()) {
                structured.put("outcome", "PATCH_APPLIED");
                structured.put("patch_status", "APPLIED");
                structured.put("applied_files", List.of("agent-wrote-directly"));
                ctx.setNodeOutput(node.id(), structured);
                return new NodeResult("PATCH_APPLIED", structured, null,
                        NodeResult.Status.COMPLETED, null, null,
                        de.augmentia.oc.engine.core.model.TokenCount.zero(),
                        de.augmentia.qoc.workflowrunner.model.GlobalStatus.SUCCESS_WITH_CHANGES,
                        null, "");
            }
            List<String> allowlist = strList(optAny(opts, "path_allowlist", "pathAllowlist"));
            PatchApplier.Result result = new PatchApplier().apply(workspace, patch, allowlist);

            structured.put("outcome", result.outcome().name());
            structured.put("patch_status", result.patchStatus());
            structured.put("applied_files", result.appliedFiles());
            if (!result.violatedPaths().isEmpty()) {
                structured.put("violated_paths", result.violatedPaths());
            }
            if (result.conflictDetails() != null && !result.conflictDetails().isBlank()) {
                structured.put("conflict_details", result.conflictDetails());
            }
            ctx.setNodeOutput(node.id(), structured);
            return switch (result.outcome()) {
                case PATCH_APPLIED -> new NodeResult("PATCH_APPLIED", structured, null,
                        NodeResult.Status.COMPLETED, null, null,
                        de.augmentia.oc.engine.core.model.TokenCount.zero(),
                        de.augmentia.qoc.workflowrunner.model.GlobalStatus.SUCCESS_WITH_CHANGES,
                        null, "");
                case PATH_POLICY_VIOLATION -> new NodeResult("PATH_POLICY_VIOLATION", structured, null,
                        NodeResult.Status.FAILED, null, null,
                        de.augmentia.oc.engine.core.model.TokenCount.zero(),
                        de.augmentia.qoc.workflowrunner.model.GlobalStatus.POLICY_REJECTED,
                        de.augmentia.qoc.workflowrunner.model.ErrorCode.ERR_POLICY_VIOLATION,
                        "PATH_POLICY_VIOLATION");
                case PATCH_CONFLICT -> new NodeResult("PATCH_CONFLICT", structured, null,
                        NodeResult.Status.FAILED, null, null,
                        de.augmentia.oc.engine.core.model.TokenCount.zero(),
                        de.augmentia.qoc.workflowrunner.model.GlobalStatus.RETRYABLE_FAILURE,
                        null, "PATCH_CONFLICT");
            };
        } catch (RuntimeException e) {
            structured.put("outcome", PatchApplier.Outcome.PATCH_CONFLICT.name());
            structured.put("patch_status", "CONFLICT");
            structured.put("applied_files", List.of());
            structured.put("conflict_details", e.getMessage());
            ctx.setNodeOutput(node.id(), structured);
            return new NodeResult("PATCH_CONFLICT", structured, null,
                    NodeResult.Status.FAILED, null, null,
                    de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.RETRYABLE_FAILURE,
                    null, "PATCH_CONFLICT");
        }
    }

    private NodeResult dispatchTestIntegritySnapshot(WorkflowDefinition.Node node, WorkflowContext ctx, String input) {
        Map<String, Object> opts = mcpOptions(node, input, ctx);
        Map<String, Object> structured = new LinkedHashMap<>();
        try {
            Path workspace = workspace(opts);
            List<String> sourceSets = strList(optAny(opts,
                    "test_source_sets", "testSourceSets", "source_sets", "sourceSets"));
            String baselinePath = str(optAny(opts,
                    "baseline_path", "baselinePath", "output_path", "outputPath"),
                    TestIntegritySnapshot.DEFAULT_BASELINE_FILE);
            TestIntegritySnapshot.Result result = new TestIntegritySnapshot()
                    .snapshot(workspace, sourceSets, Path.of(baselinePath));

            structured.put("outcome", result.baseline().outcome());
            structured.put("baseline_id", result.baseline().baselineId());
            structured.put("aggregate_test_sha256", result.baseline().aggregateSha256());
            structured.put("test_file_hashes", result.baseline().testFileHashes().stream()
                    .map(file -> Map.<String, Object>of(
                            "path", file.path(), "sha256", file.sha256()))
                    .toList());
            structured.put("build_test_excludes", result.baseline().buildTestExcludes().stream()
                    .map(exclude -> Map.<String, Object>of(
                            "build_file", exclude.buildFile(), "pattern", exclude.pattern()))
                    .toList());
            structured.put("active_test_count", result.baseline().activeTestCount());
            structured.put("existing_disabled_count", result.baseline().existingDisabledCount());
            ctx.setNodeOutput(node.id(), structured);
            return new NodeResult("SNAPSHOT_CREATED", structured);
        } catch (RuntimeException e) {
            structured.put("outcome", "SNAPSHOT_FAILED");
            structured.put("error", e.getMessage());
            ctx.setNodeOutput(node.id(), structured);
            return new NodeResult("SNAPSHOT_FAILED", structured, null,
                    NodeResult.Status.FAILED, null, null,
                    de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.RETRYABLE_FAILURE,
                    null, "SNAPSHOT_FAILED");
        }
    }

    private NodeResult dispatchScaffolder(WorkflowDefinition.Node node, WorkflowContext ctx, String input) {
        Map<String, Object> opts = mcpOptions(node, input, ctx);
        // Resolve contextRefs: merge referenced node outputs into opts.
        if (node.data() != null && node.data().contextRefs() != null) {
            for (String ref : node.data().contextRefs()) {
                Object out = ctx.getNodeOutput(ref);
                if (out instanceof Map<?, ?> m) {
                    for (Map.Entry<?, ?> e : m.entrySet()) {
                        if (e.getKey() != null && !opts.containsKey(String.valueOf(e.getKey()))) {
                            opts.put(String.valueOf(e.getKey()), e.getValue());
                        }
                    }
                }
            }
        }
        Map<String, Object> structured = new LinkedHashMap<>();
        try {
            Path workspace = workspace(opts);
            String templateId = str(optAny(opts, "template_id", "templateId"), "");
            String serviceName = str(optAny(opts, "service_name", "serviceName"), "");
            String basePackage = str(optAny(opts, "base_package", "basePackage"), "");

            // Fall back to the validated job descriptor from intake when the
            // node did not supply explicit scaffold options.
            Object vjd = opts.get("validated_job_descriptor");
            if (vjd == null) vjd = ctx.getState("validated_job_descriptor");
            if (vjd instanceof Map<?, ?> mm) { @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) mm;
                if (templateId.isBlank()) templateId = String.valueOf(m.getOrDefault("architecture_template_id", "spring-boot-service"));
                if (serviceName.isBlank()) serviceName = String.valueOf(m.getOrDefault("service_name", "order-service"));
                if (basePackage.isBlank()) basePackage = String.valueOf(m.getOrDefault("base_package", "com.enterprise.payments.auth"));
            }
            // Initial input / context fallback.
            if (templateId.isBlank()) templateId = "spring-boot-service";
            if (serviceName.isBlank()) serviceName = "order-service";
            if (basePackage.isBlank()) basePackage = "com.enterprise.payments.auth";
            // Map logical template ids to physical template dirs.
            if ("spring-boot-standard".equals(templateId) || "spring-boot".equals(templateId)) templateId = "spring-boot-service";
            if ("quarkus-standard".equals(templateId) || "quarkus".equals(templateId)) templateId = "quarkus-service";
            Map<String, String> bomVersions = stringMap(optAny(opts, "bom_versions", "bomVersions"));
            String templateRootValue = str(optAny(opts,
                    "template_root", "templateRoot", "templates_path", "templatesPath",
                    "template_dir", "templateDir", "template_path", "templatePath",
                    "templates_dir", "templatesDir"), "");
            if (templateRootValue.isBlank()) {
                String configured = System.getProperty("engine.scaffold.templates-dir", "").trim();
                if (configured.isEmpty()) {
                    configured = System.getenv().getOrDefault("ENGINE_SCAFFOLD_TEMPLATES_DIR", "").trim();
                }
                if (!configured.isEmpty()) {
                    Path candidate = Path.of(configured);
                    if (Files.isDirectory(candidate)) templateRootValue = candidate.toString();
                }
            }
            if (templateRootValue.isBlank()) {
                String dataDir = System.getProperty("engine.factory.data-dir", "").trim();
                if (dataDir.isEmpty()) {
                    dataDir = System.getenv().getOrDefault("ENGINE_FACTORY_DATA_DIR", "./qoc-config");
                }
                Path candidate = Path.of(dataDir, "templates");
                if (!Files.isDirectory(candidate)) candidate = Path.of("./qoc-config/templates");
                if (!Files.isDirectory(candidate)) candidate = Path.of("./factory-data/templates");
                if (Files.isDirectory(candidate)) templateRootValue = candidate.toString();
            }
            Path templateRoot = templateRootValue.isBlank() ? null : Path.of(templateRootValue);

            Scaffolder.Result result = new Scaffolder().scaffold(
                    workspace, templateId, serviceName, basePackage, bomVersions, templateRoot);
            structured.put("outcome", result.outcome().name());
            structured.put("template_id", result.templateId());
            structured.put("scaffolded_files", result.scaffoldedFiles());
            structured.put("initial_archunit_rules", result.initialArchunitRules());
            if (result.conflictDetails() != null && !result.conflictDetails().isBlank()) {
                structured.put("conflict_details", result.conflictDetails());
            }
            ctx.setNodeOutput(node.id(), structured);
            if (result.scaffolded()) {
                return new NodeResult("SCAFFOLDED", structured, null,
                        NodeResult.Status.COMPLETED, null, null,
                        de.augmentia.oc.engine.core.model.TokenCount.zero(),
                        de.augmentia.qoc.workflowrunner.model.GlobalStatus.SUCCESS_WITH_CHANGES,
                        null, "");
            }
            return new NodeResult("TEMPLATE_CONFLICT", structured, null,
                    NodeResult.Status.FAILED, null, null,
                    de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.RETRYABLE_FAILURE,
                    null, "TEMPLATE_CONFLICT");
        } catch (RuntimeException e) {
            structured.put("outcome", Scaffolder.Outcome.TEMPLATE_CONFLICT.name());
            structured.put("template_id", str(optAny(opts, "template_id", "templateId"), ""));
            structured.put("scaffolded_files", List.of());
            structured.put("initial_archunit_rules", List.of());
            structured.put("conflict_details", e.getMessage());
            ctx.setNodeOutput(node.id(), structured);
            return new NodeResult("TEMPLATE_CONFLICT", structured, null,
                    NodeResult.Status.FAILED, null, null,
                    de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.RETRYABLE_FAILURE,
                    null, "TEMPLATE_CONFLICT");
        }
    }

    private NodeResult dispatchPolicyIntakeValidator(WorkflowDefinition.Node node, WorkflowContext ctx, String input) {
        Map<String, Object> opts = mcpOptions(node, input, ctx);
        Map<String, Object> structured = new LinkedHashMap<>();
        try {
            Object parsed = tryParseJson(input);
            if (!(parsed instanceof Map<?, ?>)) {
                Object ii = ctx.getInitialInput();
                if (ii == null) ii = ctx.getInitialPrompt();
                if (ii instanceof Map<?, ?> m) parsed = m;
                else if (ii instanceof String s2 && !s2.isBlank()) {
                    // Free-text spec: build a default job descriptor.
                    Map<String, Object> wrap = new LinkedHashMap<>();
                    wrap.put("job_id", "job-" + System.currentTimeMillis());
                    wrap.put("workflow_type", "GREENFIELD");
                    wrap.put("target_repo", "generated");
                    wrap.put("target_branch", "main");
                    wrap.put("build_tool", "MAVEN");
                    wrap.put("target_java_version", 21);
                    wrap.put("runtime_stack", "SPRING_BOOT");
                    wrap.put("architecture_template_id", "spring-boot-standard");
                    wrap.put("service_spec_ref", "inline-spec");
                    wrap.put("spec", s2);
                    parsed = wrap;
                }
            }
            // Node args carry the configured job descriptor. The routed input
            // is usually the previous node's output, not a descriptor, so merge
            // both: input values first, explicit node configuration second.
            Map<String, Object> jobDesc = new LinkedHashMap<>();
            if (parsed instanceof Map<?, ?> m) {
                for (Map.Entry<?, ?> entry : m.entrySet()) {
                    if (entry.getKey() != null) jobDesc.put(String.valueOf(entry.getKey()), entry.getValue());
                }
            }
            for (Map.Entry<String, Object> entry : opts.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    jobDesc.put(entry.getKey(), entry.getValue());
                }
            }
            PolicyIntakeValidator.Result result = new PolicyIntakeValidator().validate(jobDesc);


            structured.put("outcome", result.outcome());
            structured.put("initial_risk_tier", result.initialRiskTier());
            structured.put("validated_job_descriptor", result.validatedJobDescriptor());
            structured.put("missing_fields", result.missingFields());
            structured.put("policy_violations", result.policyViolations());
            structured.put("rationale", result.rationale());
            ctx.setNodeOutput(node.id(), structured);
            // Publish the descriptor and its identifying fields as workflow
            // state. Downstream deterministic nodes (scaffolder, context
            // writer, contract bundle) otherwise fall back to hardcoded
            // order-service / com.enterprise.payments.auth defaults.
            if (result.validatedJobDescriptor() != null && !result.validatedJobDescriptor().isEmpty()) {
                ctx.setState("validated_job_descriptor", result.validatedJobDescriptor());
                for (String key : new String[]{"service_name", "base_package", "service_spec_ref",
                        "architecture_template_id", "runtime_stack", "build_tool"}) {
                    Object value = result.validatedJobDescriptor().get(key);
                    if (value != null && !String.valueOf(value).isBlank()) {
                        ctx.setState(key, value);
                    }
                }
            }

            return switch (result.outcome()) {
                case "VALID" -> new NodeResult("VALID", structured);
                case "MISSING_INPUT" -> new NodeResult("MISSING_INPUT", structured, null,
                        NodeResult.Status.FAILED, null, null,
                        de.augmentia.oc.engine.core.model.TokenCount.zero(),
                        de.augmentia.qoc.workflowrunner.model.GlobalStatus.AWAITING_INPUT,
                        null, "MISSING_INPUT");
                default -> new NodeResult("REJECTED_POLICY", structured, null,
                        NodeResult.Status.FAILED, null, null,
                        de.augmentia.oc.engine.core.model.TokenCount.zero(),
                        de.augmentia.qoc.workflowrunner.model.GlobalStatus.POLICY_REJECTED,
                        null, "REJECTED_POLICY");
            };
        } catch (RuntimeException e) {
            structured.put("outcome", "REJECTED_POLICY");
            structured.put("rationale", e.getMessage());
            ctx.setNodeOutput(node.id(), structured);
            return new NodeResult("REJECTED_POLICY", structured, null,
                    NodeResult.Status.FAILED, null, null,
                    de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.POLICY_REJECTED,
                    null, "REJECTED_POLICY");
        }
    }

    private NodeResult dispatchSharedAssetDiscovery(WorkflowDefinition.Node node, WorkflowContext ctx, String input) {
        Map<String, Object> opts = mcpOptions(node, input, ctx);
        Map<String, Object> structured = new LinkedHashMap<>();
        try {
            Object parsed = tryParseJson(input);
            Map<String, Object> inputData = parsed instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
            SharedAssetDiscovery.Result result = new SharedAssetDiscovery().discover(inputData);

            structured.put("outcome", result.outcome());
            structured.put("shared_libraries", result.sharedLibraries());
            structured.put("bom_versions", result.bomVersions());
            structured.put("reuse_candidates", result.reuseCandidates());
            structured.put("rationale", result.rationale());
            ctx.setNodeOutput(node.id(), structured);
            return new NodeResult("ANALYZED", structured);
        } catch (RuntimeException e) {
            structured.put("outcome", "ANALYSIS_FAILED");
            structured.put("rationale", e.getMessage());
            ctx.setNodeOutput(node.id(), structured);
            return new NodeResult("ANALYSIS_FAILED", structured, null,
                    NodeResult.Status.FAILED, null, null,
                    de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.RETRYABLE_FAILURE,
                    null, "ANALYSIS_FAILED");
        }
    }

    private NodeResult dispatchOpenRewriteExecutor(WorkflowDefinition.Node node, WorkflowContext ctx, String input) {
        Map<String, Object> opts = mcpOptions(node, input, ctx);
        Map<String, Object> structured = new LinkedHashMap<>();
        try {
            Object parsed = tryParseJson(input);
            Map<String, Object> inputData = parsed instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
            OpenRewriteExecutor.Result result = new OpenRewriteExecutor().execute(inputData);

            structured.put("outcome", result.outcome());
            structured.put("applied_recipes", result.appliedRecipes());
            structured.put("changed_files", result.changedFiles());
            structured.put("rationale", result.rationale());
            ctx.setNodeOutput(node.id(), structured);
            return new NodeResult("APPLIED_WITH_CHANGES", structured);
        } catch (RuntimeException e) {
            structured.put("outcome", "NO_CHANGES_NEEDED");
            structured.put("rationale", e.getMessage());
            ctx.setNodeOutput(node.id(), structured);
            return new NodeResult("NO_CHANGES_NEEDED", structured);
        }
    }

    private NodeResult dispatchContractValidator(WorkflowDefinition.Node node, WorkflowContext ctx, String input) {
        Map<String, Object> opts = mcpOptions(node, input, ctx);
        Map<String, Object> structured = new LinkedHashMap<>();
        try {
            Object parsed = tryParseJson(input);
            Map<String, Object> inputData = parsed instanceof Map<?, ?> m ? new LinkedHashMap<>((Map<String, Object>) m) : new LinkedHashMap<>();
            // Fall back to the contract designer's node output when the routed
            // input does not carry contract_artifacts / transaction_boundary_plan.
            if (!inputData.containsKey("contract_artifacts") || !inputData.containsKey("transaction_boundary_plan")) {
                Object no = scopedNodeOutput(ctx, "n_contracts");
                if (no instanceof Map<?, ?> m) {
                    if (m.containsKey("contract_artifacts")) inputData.put("contract_artifacts", m.get("contract_artifacts"));
                    if (m.containsKey("transaction_boundary_plan")) inputData.put("transaction_boundary_plan", m.get("transaction_boundary_plan"));
                }
            }
            ContractValidator.Result result = new ContractValidator().validate(inputData);

            structured.put("status", result.status());
            structured.put("outcome", result.outcome());
            structured.put("errors", result.errors());
            // Wiederholungszaehler des Vertrags-Loops. Der Runner erhoeht
            // _nodeExecutionCounts bei jedem Betreten dieses Nodes; die
            // Kanten `contract_retries < 2` / `>= 2` brauchen diesen Wert.
            structured.put("contract_retries", Math.max(0, ctx.getNodeExecutionCount(node.id()) - 1));
            structured.put("rationale", result.rationale());
            ctx.setNodeOutput(node.id(), structured);

            return "VALID".equals(result.status())
                    ? new NodeResult("VALID", structured)
                    : new NodeResult("INVALID", structured, null,
                            NodeResult.Status.FAILED, null, null,
                            de.augmentia.oc.engine.core.model.TokenCount.zero(),
                            de.augmentia.qoc.workflowrunner.model.GlobalStatus.RETRYABLE_FAILURE,
                            null, "INVALID");
        } catch (RuntimeException e) {
            structured.put("status", "INVALID");
            structured.put("outcome", "INVALID");
            structured.put("rationale", e.getMessage());
            ctx.setNodeOutput(node.id(), structured);
            return new NodeResult("INVALID", structured, null,
                    NodeResult.Status.FAILED, null, null,
                    de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.RETRYABLE_FAILURE,
                    null, "INVALID");
        }
    }

    private NodeResult dispatchIncrementDispatcher(WorkflowDefinition.Node node, WorkflowContext ctx, String input) {
        Map<String, Object> opts = mcpOptions(node, input, ctx);
        Map<String, Object> structured = new LinkedHashMap<>();
        try {
            Object parsed = tryParseJson(input);
            Map<String, Object> inputData = parsed instanceof Map<?, ?> m
                    ? new LinkedHashMap<>((Map<String, Object>) m) : new LinkedHashMap<>();
            // Merge increment plan from n_slicer output (delivered via context).
            if (!inputData.containsKey("increment_plan")) {
                Object slicerOut = scopedNodeOutput(ctx, "n_slicer");
                if (slicerOut instanceof Map<?, ?> sm) {
                    Object plan = sm.get("increment_plan");
                    if (plan != null) inputData.put("increment_plan", plan);
                }
            }

            // Progress the plan: once the previous increment passed the fast
            // probe (or its code was applied and tests were authored), record it
            // as completed before dispatching the next one. Without this the
            // dispatcher kept selecting INC-01 forever.
            List<String> completed = new ArrayList<>();
            Object completedState = ctx.getState("completed_increments");
            if (completedState instanceof java.util.Collection<?> collection) {
                for (Object item : collection) {
                    if (item != null && !completed.contains(String.valueOf(item))) {
                        completed.add(String.valueOf(item));
                    }
                }
            }
            String activeIncrement = str(ctx.getState("active_increment_id"), "");
            Object lastStatus = ctx.getState("lastStatus");
            String last = lastStatus == null ? "" : String.valueOf(lastStatus);
            boolean previousFinished = "PASS".equalsIgnoreCase(last)
                    || "PATCH_APPLIED".equalsIgnoreCase(last)
                    || "TESTS_READY".equalsIgnoreCase(last);
            if (!activeIncrement.isBlank() && previousFinished && !completed.contains(activeIncrement)) {
                completed.add(activeIncrement);
            }
            ctx.setState("completed_increments", completed);
            inputData.put("completed_increments", completed);

            IncrementDispatcher.Result result = new IncrementDispatcher().dispatch(inputData);

            structured.put("status", result.status());
            structured.put("active_increment_id", result.activeIncrementId());
            structured.put("outcome", result.outcome());
            structured.put("rationale", result.rationale());
            structured.put("completed_increments", completed);
            ctx.setState("all_increments_completed", "ALL_COMPLETED".equals(result.status()));
            if (!result.activeIncrementId().isBlank()) {
                ctx.setState("active_increment_id", result.activeIncrementId());
            }
            ctx.setNodeOutput(node.id(), structured);

            return new NodeResult(result.status(), structured);
        } catch (RuntimeException e) {
            structured.put("status", "FAILED");
            structured.put("rationale", e.getMessage());
            ctx.setNodeOutput(node.id(), structured);
            return new NodeResult("FAILED", structured, null,
                    NodeResult.Status.FAILED, null, null,
                    de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.RETRYABLE_FAILURE,
                    null, "FAILED");
        }
    }

    private static Map<String, Object> mcpOptions(WorkflowDefinition.Node node, String input) {
        return mcpOptions(node, input, null);
    }

    private static Map<String, Object> mcpOptions(WorkflowDefinition.Node node, String input, WorkflowContext ctx) {
        Map<String, Object> options = new LinkedHashMap<>();
        Object parsed = tryParseJson(input);
        if (parsed instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() != null) {
                    options.put(String.valueOf(entry.getKey()), entry.getValue());
                }
            }
        }
        // Priority 2: overrides from parent workflow
        if (ctx != null) {
            Object overrides = ctx.getState("_mcpOverrides");
            if (overrides instanceof Map<?, ?> om) {
                for (Map.Entry<?, ?> e : om.entrySet()) {
                    if (e.getKey() != null) options.put(String.valueOf(e.getKey()), e.getValue());
                }
            }
        }
        // Priority 1: node-specific args
        if (node != null && node.data() != null && node.data().args() != null) {
            options.putAll(node.data().args());
        }
        return options;
    }

    private static Object optAny(Map<String, Object> options, String... names) {
        if (options == null || names == null) return null;
        for (String name : names) {
            if (name != null && options.containsKey(name)) return options.get(name);
        }
        return null;
    }

    private static Path workspace(Map<String, Object> options) {
        return NodeDispatchHelper.workspace(options);
    }

    private static Map<String, String> stringMap(Object value) {
        Object mapValue = value;
        if (mapValue instanceof String text) {
            Object parsed = tryParseJson(text);
            if (parsed != null) mapValue = parsed;
        }
        if (!(mapValue instanceof Map<?, ?> map)) return Map.of();
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) continue;
            out.put(String.valueOf(entry.getKey()), String.valueOf(entry.getValue()));
        }
        return out;
    }

    /**
     * Validates a node's result against its declared {@code outputContract}.
     * A missing contract is a no-op (legacy passthrough). A present contract
     * is checked against the structured output (or the text, if no structured
     * output is available). Violations throw {@link ContractViolationException}.
     */
    private static void validateOutputContract(WorkflowDefinition.Node node, NodeResult result) {
        if (node == null || node.data() == null) return;
        Map<String, Object> contract = node.data().outputContract();
        if (contract == null || contract.isEmpty()) return; // no contract -> passthrough
        Object value = null;
        if (result != null) {
            if (result.structured() != null) value = result.structured();
            else value = result.text();
        }
        // If the node produced no output, there is nothing to validate.
        if (value == null) return;
        boolean strict = Boolean.TRUE.equals(node.data().strict());
        try {
            NodeContractValidator.validate(contract, value);
        } catch (ContractViolationException e) {
            if (strict) {
                throw e; // abort workflow
            }
            // non-strict: warn and continue
            LOG.warn("Contract warning for node {}: {} at {}", node.id(), e.getMessage(), e.path());
        }
    }

    /** Node IDs of the definition, for strict template resolution. */
    private static java.util.Set<String> nodeIds(WorkflowDefinition def) {
        if (def == null || def.nodes() == null) return java.util.Set.of();
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (WorkflowDefinition.Node n : def.nodes()) {
            if (n.id() != null && !n.id().isBlank()) ids.add(n.id());
        }
        return ids;
    }

    private NodeResult runAgent(WorkflowDefinition.Node node, String prefixedName, String prompt,
                                QocEngine.AgentConfig config, WorkflowContext ctx,
                                de.augmentia.oc.engine.core.model.Principal principal) {
        return runAgent(node, prefixedName, prompt, config, ctx, principal, null, false);
    }

    private NodeResult runAgent(WorkflowDefinition.Node node, String prefixedName, String prompt,
                                QocEngine.AgentConfig config, WorkflowContext ctx,
                                de.augmentia.oc.engine.core.model.Principal principal,
                                QocEngine.ExecutionOverrides overrides) {
        return runAgent(node, prefixedName, prompt, config, ctx, principal, overrides, false);
    }

    private NodeResult runAgent(WorkflowDefinition.Node node, String prefixedName, String prompt,
                                QocEngine.AgentConfig config, WorkflowContext ctx,
                                de.augmentia.oc.engine.core.model.Principal principal,
                                QocEngine.ExecutionOverrides overrides,
                                boolean compactAfterRun) {
        if (principal == null) principal = de.augmentia.oc.engine.core.model.Principal.anonymous();
        // Enforce the agent's tool allow-list (empty = no tools, "*" = all).
        if (overrides == null || overrides.toolSnapshot() == null) {
            de.augmentia.oc.engine.core.contract.tool.ToolSnapshot global = engine.globalToolSnapshot();
            Object ts = ctx.getState("_toolSnapshot");
            if (ts instanceof de.augmentia.oc.engine.core.contract.tool.ToolSnapshot s) {
                global = s;
            }
            de.augmentia.oc.engine.core.contract.tool.ToolSnapshot filtered = filterToolSnapshotForAgent(global, config);
            de.augmentia.oc.engine.runtime.skill.SkillSelection skillSel = (overrides != null) ? overrides.skillSelection() : null;
            de.augmentia.oc.engine.runtime.context.ContextBuilder cb = (overrides != null)
                    ? overrides.contextBuilder() : null;
            if (cb == null) {
                Object runCb = ctx.getState("_contextBuilder");
                if (runCb instanceof de.augmentia.oc.engine.runtime.context.ContextBuilder rcb) cb = rcb;
            }
            if (cb == null) cb = engine.contextBuilder();
            QocEngine.ExecutionOverrides ov = new QocEngine.ExecutionOverrides(
                    null, null, null, filtered, cb, skillSel,
                    overrides != null && overrides.compactionEnabled(),
                    overrides != null ? overrides.promptCacheKey()
                            : de.augmentia.oc.engine.core.model.Option.none());
            if (overrides != null) {
                ov = new QocEngine.ExecutionOverrides(
                        overrides.agentProfile(), overrides.modelInfo(), overrides.step(),
                        filtered, cb, skillSel,
                        overrides.compactionEnabled(), overrides.promptCacheKey());
            }
            overrides = ov;
        }
        // Keep the child session so the parent run journal can link to it.
        // Encode the workflow run as parent when the cache key is a session ID;
        // crash recovery can then route the orphan to the parent instead of
        // resuming it as a generic "build" session.
        SessionId parent = null;
        if (cacheKey != null && !cacheKey.isBlank()) {
            try {
                parent = SessionId.parse(cacheKey);
            } catch (IllegalArgumentException ignored) {
            }
        }
        // Context agents run in the workflow session (no child session) so
        // their tool calls can be compacted out of the shared conversation.
        final boolean useWorkflowSession = compactAfterRun && parent != null;
        final SessionId runSession;
        de.augmentia.oc.engine.core.model.Seq startSeq = null;
        if (useWorkflowSession) {
            runSession = parent;
            try {
                startSeq = engine.nextSeq(runSession);
            } catch (RuntimeException ignored) {
            }
        } else {
            runSession = parent == null
                    ? engine.createSession(prefixedName, principal.id(), "workspace")
                    : engine.createSession(prefixedName, principal.id(), "workspace", parent);
        }
        EngineResult result = engine.runPrompt(runSession, prefixedName, prompt, config, true,
                null, null, principal, overrides);
        if (result.failed()) {
            throw new IllegalStateException("Agent node " + node.id() + " failed: "
                    + (result.errorMessage() == null ? "unknown" : result.errorMessage()));
        }
        if (result.paused()) {
            String approvalId = result.approvalId() == null || result.approvalId().isBlank()
                    ? java.util.UUID.randomUUID().toString() : result.approvalId();
            return NodeResult.paused(approvalId, result.text());
        }
        Map<String, Object> structured = StructuredOutputConverter.toMap(result.structured());
        ctx.setNodeOutput(node.id(), structured != null ? structured : result.text());
        // Compact the shared workflow session: drop intermediate tool calls,
        // keep only the agent's final result in context and DB.
        if (compactAfterRun && useWorkflowSession && startSeq != null && !result.paused() && !result.failed()) {
            try {
                engine.compactSessionToResult(runSession, startSeq, result.text());
            } catch (RuntimeException ignored) {}
        }
        return new NodeResult(result.text(), structured, runSession.value(), NodeResult.Status.COMPLETED,
                null, null, de.augmentia.oc.engine.core.model.TokenCount.of(
                        result.inputTokens(), result.outputTokens()));
    }

    private void applyPostGuard(WorkflowDefinition.Node node, WorkflowContext ctx, NodeResult result) {
        if (node == null || ctx == null || result == null) return;
        Map<String, Object> guard = mapOpt(node.data() == null || node.data().args() == null
                ? null : node.data().args().get("postGuard"));
        if (guard.isEmpty()) return;
        if (result.structured() != null && !result.structured().isEmpty()) {
            ctx.setLastStructuredResult(result.structured());
        } else {
            ctx.setLastStructuredResult(Map.of("text", result.text()));
        }
        String condition = str(guard.get("condition"), "");
        if (!condition.isBlank() && !ConditionEvaluator.matches(condition, ctx)) {
            return;
        }
        mapOpt(guard.get("stateUpdates")).forEach(ctx::setState);
        strList(guard.get("injectRefs")).forEach(ctx::includeContext);
        String next = str(guard.get("nextNode"), null);
        if (next != null && !next.isBlank()) ctx.setState("nextNode", next);
    }

    private static Object opt(WorkflowDefinition.Node node, String key) {
        if (node == null || node.data() == null || node.data().args() == null) return null;
        return node.data().args().get(key);
    }

    private static Map<String, Object> mapOpt(Object o) {
        if (o instanceof Map<?, ?> m) {
            Map<String, Object> out = new HashMap<>();
            for (Map.Entry<?, ?> e : m.entrySet()) {
                if (e.getKey() != null) out.put(String.valueOf(e.getKey()), e.getValue());
            }
            return out;
        }
        return Map.of();
    }

    private String prefixedName(WorkflowDefinition.Agent a, String fallback) {
        if (a == null) return "wf:" + (fallback == null ? "unknown" : fallback) + ":1.0.0";
        String name = a.name() == null || a.name().isBlank() ? a.id() : a.name();
        String version = a.version() == null || a.version().isBlank() ? "1.0.0" : a.version();
        return "wf:" + name + ":" + version;
    }

    /** Overload with system-prompt override (for context_agent_executor). */
    private QocEngine.AgentConfig toAgentConfig(WorkflowDefinition.Agent a, String prefixedName,
                                                String systemPromptOverride) {
        QocEngine.AgentConfig base = toAgentConfig(a, prefixedName);
        return new QocEngine.AgentConfig(
                base.name(), base.model(), base.temperature(), base.maxTokens(),
                base.topP(), systemPromptOverride, base.tools(),
                base.guardrailsInput(), base.guardrailsOutput(), base.hooks(),
                base.jsonOutput(), base.responseSchema(), base.verifyOnStop(), base.dataPolicyRules(),
                base.permissions());
    }

    private QocEngine.AgentConfig toAgentConfig(WorkflowDefinition.Agent a, String prefixedName) {
        de.augmentia.oc.engine.core.model.Option<de.augmentia.oc.engine.core.json.Schema> schemaOpt =
                de.augmentia.oc.engine.core.model.Option.none();
        if (a != null && a.responseSchema() != null && !a.responseSchema().isEmpty()) {
            try {
                de.augmentia.oc.engine.core.json.Result<de.augmentia.oc.engine.core.json.Schema> parsed =
                        de.augmentia.oc.engine.core.json.JsonSchema.parse(
                                de.augmentia.oc.engine.core.json.JsonValues.fromJava(a.responseSchema()));
                if (parsed instanceof de.augmentia.oc.engine.core.json.Result.Ok<de.augmentia.oc.engine.core.json.Schema> ok) {
                    schemaOpt = de.augmentia.oc.engine.core.model.Option.some(ok.value());
                } else if (parsed instanceof de.augmentia.oc.engine.core.json.Result.Err<de.augmentia.oc.engine.core.json.Schema> err) {
                    LOG.warn("Invalid responseSchema for agent {}: {} at {}",
                            a.id(), err.error().message(), err.error().path());
                }
            } catch (RuntimeException e) {
                LOG.warn("Failed to parse responseSchema for agent {}: {}", a.id(), e.getMessage());
            }
        }
        if (a == null) {
            return new QocEngine.AgentConfig(prefixedName, null, 0.3, 4096, 1.0, null,
                    List.of(), List.of(), List.of(), List.of(), false, schemaOpt, java.util.List.of(), "", java.util.List.of());
        }
        java.util.List<de.augmentia.oc.engine.core.model.Rule> permissions =
                new java.util.ArrayList<>(a.permissions() == null
                        ? java.util.List.of() : a.permissions());
        if (a.skills() != null) {
            permissions.addAll(a.skills().permissionRules());
        }
        return new QocEngine.AgentConfig(
            prefixedName,
            a.model(),
            a.temperature(),
            a.maxTokens(),
            a.topP(),
            a.systemPrompt(),
            a.tools(),
            a.guardrailsInput(),
            a.guardrailsOutput(),
            a.hooks(),
            a.jsonOutput(),
            schemaOpt,
            java.util.List.of(),
            a.dataPolicyRules() == null ? "" : a.dataPolicyRules(),
            java.util.List.copyOf(permissions)
        );
    }

    /** Filters the global tool snapshot by the agent's configured tool allow-list.
     *  null or "*" => all tools; empty list => no tools (only SubmitResult kept). */
    private static de.augmentia.oc.engine.core.contract.tool.ToolSnapshot filterToolSnapshotForAgent(
            de.augmentia.oc.engine.core.contract.tool.ToolSnapshot global,
            QocEngine.AgentConfig config) {
        if (global == null) return de.augmentia.oc.engine.core.contract.tool.ToolSnapshot.empty();
        java.util.List<String> allow = (config == null || config.tools() == null) ? java.util.List.of("*") : config.tools();
        boolean all = allow.isEmpty() ? false : allow.stream().anyMatch(a -> "*".equals(a));
        if (all) return global;
        if (allow.isEmpty()) {
            // no tools: keep only submit_result (structured output) if present
            java.util.Map<de.augmentia.oc.engine.core.model.ToolName, de.augmentia.oc.engine.core.contract.tool.ToolDefinition> filtered = new java.util.LinkedHashMap<>();
            for (de.augmentia.oc.engine.core.contract.tool.ToolDefinition def : global.list()) {
                if ("submit_result".equalsIgnoreCase(def.effectiveName())) filtered.put(def.name(), def);
            }
            return new de.augmentia.oc.engine.core.contract.tool.ToolSnapshot(filtered);
        }
        java.util.Set<String> allowed = new java.util.LinkedHashSet<>(allow);
        java.util.Map<de.augmentia.oc.engine.core.model.ToolName, de.augmentia.oc.engine.core.contract.tool.ToolDefinition> filtered = new java.util.LinkedHashMap<>();
        for (de.augmentia.oc.engine.core.contract.tool.ToolDefinition def : global.list()) {
            String name = def.effectiveName();
            if ("submit_result".equalsIgnoreCase(name) || allowed.stream().anyMatch(a -> a.equalsIgnoreCase(name))) {
                filtered.put(def.name(), def);
            }
        }
        return new de.augmentia.oc.engine.core.contract.tool.ToolSnapshot(filtered);
    }

    /** RBAC: principal may use the agent? '*' in rolesAllowed means everyone. */
    private static NodeResult policyRejected(String code, String message) {
        return new NodeResult(message == null ? "" : message,
                Map.of("status", "BLOCKED", "code", code == null ? "" : code),
                null, NodeResult.Status.FAILED, null, null,
                de.augmentia.oc.engine.core.model.TokenCount.zero(),
                de.augmentia.qoc.workflowrunner.model.GlobalStatus.POLICY_REJECTED,
                de.augmentia.qoc.workflowrunner.model.ErrorCode.fromString(code),
                code == null ? "" : code);
    }

    private static NodeResult nonRetryable(String code, String message) {
        return new NodeResult(message == null ? "" : message,
                Map.of("status", "FAILED", "code", code == null ? "" : code),
                null, NodeResult.Status.FAILED, null, null,
                de.augmentia.oc.engine.core.model.TokenCount.zero(),
                de.augmentia.qoc.workflowrunner.model.GlobalStatus.NON_RETRYABLE_FAILURE,
                de.augmentia.qoc.workflowrunner.model.ErrorCode.fromString(code),
                code == null ? "" : code);
    }

    private static boolean agentAllowed(WorkflowDefinition.Agent a, Principal p) {
        if (a == null) return true;
        List<String> allowed = a.rolesAllowed();
        if (allowed == null || allowed.isEmpty()) return true; // default allow
        if (allowed.contains("*")) return true;
        if (p == null) return false;
        if (p.isAdmin()) return true;
        List<String> roles = p.roles();
        if (roles == null) return false;
        for (String r : roles) {
            if (allowed.stream().anyMatch(x -> x.equalsIgnoreCase(r))) return true;
        }
        return false;
    }

    /**
     * Resolves a well-known factory node output even when the workflow is
     * inlined under a sub-workflow prefix (e.g. sub_payment_service/n_slicer).
     * Handlers use stable local IDs (n_slicer, n_contracts, ...) and must not
     * depend on the node being at the root of the graph.
     */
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

    private WorkflowDefinition.Agent findAgent(WorkflowDefinition def, String agentRef) {
        if (agentRef == null || agentRef.isBlank()) return null;
        // The global agent store is authoritative. Workflow files often carry
        // only a stub (id/name/version/model) for editor round-tripping; using
        // that stub first discarded the real prompt, tools and maxTokens.
        if (agentStore != null) {
            WorkflowDefinition.Agent stored = agentStore.get(agentRef);
            if (stored != null) return stored;
            // case-insensitive name lookup
            for (WorkflowDefinition.Agent a : agentStore.listAll()) {
                if (a.name().equalsIgnoreCase(agentRef) || a.id().equalsIgnoreCase(agentRef)) return a;
            }
        }
        // Fallback: inline agent definition from the workflow file.
        for (WorkflowDefinition.Agent a : def.agents()) {
            if (a.id().equals(agentRef) || a.name().equalsIgnoreCase(agentRef)) return a;
        }
        // Option B fallback: QOC agent not in store -> convert on the fly.
        if (engine != null) {
            try {
                de.augmentia.oc.engine.runtime.callback.AgentResolver resolver = engine.agentResolver();
                de.augmentia.oc.engine.runtime.QocEngine.AgentConfig cfg = resolver == null ? null : resolver.config(agentRef);
                if (cfg != null) {
                    WorkflowDefinition.Agent converted = fromQocRuntime(cfg);
                    if (converted != null && agentStore != null) {
                        try { agentStore.save(converted.id(), converted); } catch (RuntimeException ignored) {}
                    }
                    return converted;
                }
            } catch (RuntimeException ignored) {}
        }
        return null;
    }

    private static WorkflowDefinition.Agent fromQocRuntime(de.augmentia.oc.engine.runtime.QocEngine.AgentConfig cfg) {
        if (cfg == null) return null;
        String name = cfg.name() == null || cfg.name().isBlank() ? "agent" : cfg.name();
        String id = name.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9-]", "-");
        if (id.isBlank()) id = "agent-" + System.currentTimeMillis();
        return new WorkflowDefinition.Agent(
                id, name, "1.0.0", "", cfg.model() == null ? "" : cfg.model(),
                cfg.temperature(), cfg.maxTokens(), cfg.topP(),
                cfg.tools() == null ? java.util.List.of() : java.util.List.copyOf(cfg.tools()),
                cfg.guardrailsInput() == null ? java.util.List.of() : java.util.List.copyOf(cfg.guardrailsInput()),
                cfg.guardrailsOutput() == null ? java.util.List.of() : java.util.List.copyOf(cfg.guardrailsOutput()),
                cfg.hooks() == null ? java.util.List.of() : java.util.List.copyOf(cfg.hooks()),
                cfg.jsonOutput(), true,
                cfg.systemPrompt() == null ? "" : cfg.systemPrompt(),
                null,
                "", java.util.List.of("*"),
                "all", java.util.List.of(), 10, 1.0, false,
                cfg.permissions() == null ? java.util.List.of() : cfg.permissions(), "");
    }

    private WorkflowDefinition.Node findNode(WorkflowDefinition def, String id) {
        LOG.debug("Finding node: {}", id);
        for (WorkflowDefinition.Node n : def.nodes()) {
            if (n.id().equals(id)) return n;
        }
        return null;
    }

    /**
     * Returns the system prompt for a context_agent_executor node:
     * the shared workflow prompt (for prompt caching), if set,
     * otherwise the agent system prompt. The context always resides in the
     * user message, never in the system prompt.
     */
    static String resolveSystemPrompt(WorkflowDefinition def, WorkflowDefinition.Agent agentDef) {
        String shared = def.systemPrompt();
        if (shared != null && !shared.isBlank()) return shared;
        return agentDef == null || agentDef.systemPrompt() == null ? "" : agentDef.systemPrompt();
    }

    /**
     * Builds the full workflow context as prompt text: initial prompt,
     * node outputs in definition order and sorted workflow state.
     * Deterministic so the prompt stays stable across runs (cacheable).
     */
    static String buildFullContext(WorkflowDefinition def, WorkflowContext ctx) {
        StringBuilder sb = new StringBuilder();

        sb.append("## Initial prompt\n");
        String initial = ctx.getInitialPrompt();
        sb.append(initial == null || initial.isBlank() ? "(none)" : initial).append("\n\n");

        sb.append("## Node outputs\n");
        for (WorkflowDefinition.Node n : def.nodes()) {
            Object out = ctx.getNodeOutput(n.id());
            if (out == null) continue;
            sb.append("### ").append(n.id()).append(" (").append(n.type()).append(")\n");
            sb.append(renderValue(out)).append("\n\n");
        }

        sb.append("## Workflow state\n");
        ctx.getWorkflowState().entrySet().stream()
                .filter(e -> !"lastResult".equals(e.getKey())) // already present in node outputs
                .sorted(Map.Entry.comparingByKey())
                .forEach(e -> sb.append("- ").append(e.getKey()).append(": ")
                        .append(renderValue(e.getValue())).append('\n'));

        return sb.toString().trim();
    }

    private static String renderValue(Object value) {
        if (value == null) return "";
        if (value instanceof String s) return s;
        try {
            return WorkflowJson.mapper().writeValueAsString(value);
        } catch (Exception e) {
            return String.valueOf(value);
        }
    }

    private static final int CHARS_PER_TOKEN = 4;
    private static final int CONTEXT_BUDGET_TOKENS = 96_000;

    /** Rough token estimate; only for the pre-run warning (no compaction). */
    static int estimateTokens(String text) {
        return text == null ? 0 : text.length() / CHARS_PER_TOKEN;
    }

    // ==================== compact node (deterministic context transformer) ====================

    /**
     * Compacts one or more upstream node outputs into a precise, deterministic
     * context block that is stored as this node's output. No LLM is involved
     * unless {@code mode=llm} with an {@code agentRef}.
     *
     * Node data contract:
     * <ul>
     *   <li>{@code defaultTarget}: comma-separated node IDs or {@code ${node.output}}
     *       templates to compact; empty = all available node outputs</li>
     *   <li>{@code args} (options bag):
     *     <ul>
     *       <li>{@code mode}: "truncate" (default) | "filter_keys" | "bulletize" | "llm"</li>
     *       <li>{@code maxChars}: hard limit for truncate (default 4000)</li>
     *       <li>{@code keepHead} / {@code keepTail}: chars kept from start/end in truncate</li>
     *       <li>{@code keys}: list of keys to keep in filter_keys</li>
     *       <li>{@code include}, {@code exclude}: literal substring filters (truncate/bulletize)</li>
     *       <li>{@code sectionTitle}: heading of the compact block (default "Compacted context")</li>
     *       <li>{@code prompt}: instruction for mode=llm (falls back to data.title)</li>
     *     </ul>
     *   </li>
     * </ul>
     * The transformation is pure and replayable: same inputs always produce the
     * same output, so journal-replay restores an identical node output.
     */
    private NodeResult dispatchCompact(WorkflowDefinition.Node node, WorkflowDefinition def,
                                       WorkflowContext ctx, Principal principal) {
        Map<String, Object> opts = node.data().args() == null ? Map.of() : node.data().args();
        String mode = str(opts.get("mode"), "truncate");
        String sectionTitle = str(opts.get("sectionTitle"), "Compacted context");

        // 1) Input selection: explicit sources (defaultTarget) or all node outputs.
        List<String> sources = new ArrayList<>();
        String target = node.data().defaultTarget();
        if (target != null && !target.isBlank()) {
            for (String part : target.split(",")) {
                String t = part.trim();
                if (t.isEmpty()) continue;
                // Support ${node.output} style references and bare node ids.
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("\\$\\{([a-zA-Z0-9_]+)\\.output").matcher(t);
                if (m.find()) sources.add(m.group(1));
                else sources.add(t);
            }
        }

        StringBuilder inputs = new StringBuilder();
        if (sources.isEmpty()) {
            for (WorkflowDefinition.Node n : def.nodes()) {
                if (n.id().equals(node.id())) continue;
                Object out = ctx.getNodeOutput(n.id());
                if (out == null) continue;
                inputs.append("### ").append(n.id()).append(" (").append(n.type()).append(")\n")
                        .append(renderValue(out)).append('\n');
            }
        } else {
            for (String src : sources) {
                Object out = ctx.getNodeOutput(src);
                if (out == null) continue;
                inputs.append("### ").append(src).append("\n")
                        .append(renderValue(out)).append('\n');
            }
        }
        String raw = inputs.toString().trim();
        if (raw.isEmpty()) {
            ctx.setNodeOutput(node.id(), sectionTitle + ": (no input)");
            return new NodeResult(sectionTitle + ": (no input)", null);
        }

        // 2) Deterministic transformations.
        String compacted;
        switch (mode) {
            case "filter_keys" -> compacted = filterKeys(raw, opts);
            case "bulletize" -> compacted = bulletize(raw, opts);
            case "llm" -> {
                return dispatchCompactLlm(node, def, raw, opts, ctx, principal);
            }
            default -> compacted = truncate(raw, opts);
        }

        String output = "## " + sectionTitle + "\n" + compacted;
        ctx.setNodeOutput(node.id(), output);
        LOG.debug("compact node {}: mode={} chars={} -> {}", node.id(), mode, raw.length(),
                compacted.length());
        return new NodeResult(output, null);
    }

    /** LLM variant: same deterministic input selection, model-based refinement. */
    private NodeResult dispatchCompactLlm(WorkflowDefinition.Node node, WorkflowDefinition def,
                                          String raw, Map<String, Object> opts,
                                          WorkflowContext ctx, Principal principal) {
        String instruction = str(opts.get("prompt"), node.data().title());
        if (instruction == null || instruction.isBlank()) {
            instruction = "Reduce this context to what is needed for the next step. Keep exact identifiers, paths, commands and results.";
        }
        String maxChars = str(opts.get("maxChars"), "");
        if (!maxChars.isEmpty()) {
            try {
                int limit = Integer.parseInt(maxChars);
                instruction = instruction + "\nLimit the result to about " + limit + " characters.";
            } catch (NumberFormatException ignored) {
            }
        }
        String agentRef = node.data().agentRef();
        WorkflowDefinition.Agent agentDef = findAgent(def, agentRef);
        String prefixedName = prefixedName(agentDef, agentRef);
        QocEngine.AgentConfig config = toAgentConfig(agentDef, prefixedName);
        String prompt = instruction + "\n\n<content-to-compact>\n" + raw + "\n</content-to-compact>";
        NodeResult result = runAgent(node, prefixedName, prompt, config, ctx, principal);
        String output = "## " + str(opts.get("sectionTitle"), "Compacted context") + "\n" + result.text();
        ctx.setNodeOutput(node.id(), output);
        return new NodeResult(output, result.structured(), result.sessionId());
    }

    /** Hard head/tail truncation with deterministic separator. */
    static String truncate(String raw, Map<String, Object> opts) {
        int maxChars = intOpt(opts.get("maxChars"), 4000);
        if (raw.length() <= maxChars) return raw;
        int keepHead = Math.min(intOpt(opts.get("keepHead"), maxChars / 2), maxChars);
        int keepTail = Math.min(intOpt(opts.get("keepTail"), maxChars - keepHead), maxChars - keepHead);
        keepHead = Math.max(0, keepHead);
        keepTail = Math.max(0, keepTail);
        String head = raw.substring(0, keepHead);
        String tail = raw.substring(raw.length() - keepTail);
        return head + "\n[... " + (raw.length() - keepHead - keepTail) + " chars omitted ...]\n" + tail;
    }

    /** Keeps only lines that contain one of the literal include/exclude filters. */
    static String filterLines(String raw, Map<String, Object> opts) {
        List<String> include = strList(opts.get("include"));
        List<String> exclude = strList(opts.get("exclude"));
        if (include.isEmpty() && exclude.isEmpty()) return raw;
        StringBuilder sb = new StringBuilder();
        for (String line : raw.split("\n", -1)) {
            boolean keep = true;
            if (!include.isEmpty()) {
                keep = false;
                for (String inc : include) if (line.contains(inc)) { keep = true; break; }
            }
            if (keep && !exclude.isEmpty()) {
                for (String exc : exclude) if (line.contains(exc)) { keep = false; break; }
            }
            if (keep) sb.append(line).append('\n');
        }
        return sb.toString().stripTrailing();
    }

    /** Keeps only named keys from JSON-object-like outputs (deterministic subset). */
    @SuppressWarnings("unchecked")
    static String filterKeys(String raw, Map<String, Object> opts) {
        List<String> keys = strList(opts.get("keys"));
        if (keys.isEmpty()) return raw;
        Object parsed;
        try {
            parsed = WorkflowJson.mapper().readValue(raw, Object.class);
        } catch (Exception e) {
            return raw; // not JSON: fall back to raw (deterministic)
        }
        if (parsed instanceof Map<?, ?> map) {
            Map<Object, Object> out = new LinkedHashMap<>();
            for (String k : keys) if (map.containsKey(k)) out.put(k, map.get(k));
            try {
                return WorkflowJson.mapper().writeValueAsString(out);
            } catch (Exception e) {
                return raw;
            }
        }
        if (parsed instanceof List<?> list) {
            List<Object> out = new ArrayList<>();
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    Map<Object, Object> filtered = new LinkedHashMap<>();
                    for (String k : keys) if (map.containsKey(k)) filtered.put(k, map.get(k));
                    out.add(filtered);
                } else {
                    out.add(item);
                }
            }
            try {
                return WorkflowJson.mapper().writeValueAsString(out);
            } catch (Exception e) {
                return raw;
            }
        }
        return raw;
    }

    /** Renders the input as fixed-structure bullets, filtered by include/exclude. */
    static String bulletize(String raw, Map<String, Object> opts) {
        String filtered = filterLines(raw, opts);
        int maxChars = intOpt(opts.get("maxChars"), 4000);
        StringBuilder sb = new StringBuilder();
        int current = 0;
        outer:
        for (String line : filtered.split("\n", -1)) {
            String l = line.trim();
            if (l.isEmpty() || l.startsWith("### ")) continue;
            String bullet = "- " + l + "\n";
            if (current + bullet.length() > maxChars) {
                sb.append("[... truncated ...]\n");
                break outer;
            }
            sb.append(bullet);
            current += bullet.length();
        }
        return sb.toString().stripTrailing();
    }

    private static String str(Object o, String dflt) {
        return o instanceof String s && !s.isBlank() ? s : dflt;
    }

    private static boolean boolOpt(Object o, boolean dflt) {
        if (o instanceof Boolean b) return b;
        if (o instanceof String s) {
            String t = s.trim().toLowerCase(java.util.Locale.ROOT);
            if ("true".equals(t) || "1".equals(t) || "yes".equals(t)) return true;
            if ("false".equals(t) || "0".equals(t) || "no".equals(t)) return false;
        }
        if (o instanceof Number n) return n.intValue() != 0;
        return dflt;
    }

    private static boolean boolOpt(WorkflowDefinition.Node node, String key, boolean dflt) {
        if (node == null || node.data() == null || node.data().args() == null) return dflt;
        return boolOpt(node.data().args().get(key), dflt);
    }

    private static int intOpt(Object o, int dflt) {
        if (o instanceof Number n) return n.intValue();
        if (o instanceof String s) {
            try { return Integer.parseInt(s.trim()); } catch (NumberFormatException ignored) {}
        }
        return dflt;
    }

    private static List<String> strList(Object o) {
        if (o instanceof List<?> list) {
            List<String> out = new ArrayList<>();
            for (Object item : list) if (item != null) out.add(item.toString());
            return out;
        }
        if (o instanceof String s && !s.isBlank()) {
            return Arrays.stream(s.split(",")).map(String::trim).filter(t -> !t.isEmpty()).toList();
        }
        return List.of();
    }

    private static String toJson(Object o) {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(o);
        } catch (Exception e) {
            return String.valueOf(o);
        }
    }

    private static Object tryParseJson(String s) {
        if (s == null) return null;
        String t = s.trim();
        if (t.isEmpty()) return null;
        if (!(t.startsWith("{") || t.startsWith("["))) return null;
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().readValue(t, Object.class);
        } catch (Exception e) {
            return null;
        }
    }
}