package de.augmentia.oc.engine.runtime;

import de.augmentia.oc.engine.core.wiring.ExtensionPorts;
import de.augmentia.oc.engine.core.wiring.Stores;
import de.augmentia.oc.engine.core.wiring.StorageConfig;
import de.augmentia.oc.engine.core.wiring.StorageKind;
import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.EngineResult;
import de.augmentia.oc.engine.core.model.Location;
import de.augmentia.oc.engine.core.model.MemoryScope;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.model.SessionInfo;
import de.augmentia.oc.engine.core.model.Seq;
import de.augmentia.oc.engine.core.port.runtime.Clock;
import de.augmentia.oc.engine.core.port.store.SessionStore;
import de.augmentia.oc.engine.core.port.world.FileSystem;
import de.augmentia.oc.engine.runtime.execution.Coordinator;
import de.augmentia.oc.engine.runtime.execution.ExecutionRunner;
import de.augmentia.oc.engine.runtime.execution.ExecutionScope;
import de.augmentia.oc.engine.runtime.session.core.SessionService;
import de.augmentia.oc.engine.runtime.claim.ClaimLease;
import de.augmentia.oc.engine.runtime.callback.EventPublisher;
import de.augmentia.oc.engine.runtime.callback.AgentResolver;
import de.augmentia.oc.engine.runtime.callback.TracerProvider;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Framework-neutral facade for the QOC session engine.
 *
 * <p>Can be instantiated without Quarkus, Spring, or any DI framework.
 * Uses {@link StorageFactory} to select storage backends per port.</p>
 *
 * <p>This is the entry point for embedding QOC as a library (e.g. in AgentFlow).</p>
 */
public final class QocEngine {

private static final java.util.logging.Logger LOG =
        java.util.logging.Logger.getLogger(QocEngine.class.getName());

private static final int MAX_RESUME_ATTEMPTS = 10;

/**
 * Configuration for the QOC engine (resilience, turn policy, etc.).
 */
public static record EngineConfig(
        long retryDelay1Seconds,
        long retryDelay2Seconds,
        int retryMaxAttempts,
        boolean preflightEnabled,
        long preflightTtlSeconds,
        long preflightTimeoutSeconds,
        boolean preflightDnsEnabled,
        boolean preflightHttpCheckEnabled,
        int loopDetectionThreshold,
        boolean triageEnabled,
        int triageMaxAttempts,
        boolean webhookEnabled,
        String webhookUrl,
        String webhookFormat,
        long stepTimeoutSeconds,
        int maxTurnToolCalls,
        long maxTurnTokens,
        long maxTurnWallMinutes,
        /** Effective model context window in tokens (proactive compaction). */
        int contextWindow,
        /** Fraction of the context window that triggers proactive compaction (0 disables). */
        double compactionThreshold
) {
    public EngineConfig {
        if (retryDelay1Seconds <= 0) retryDelay1Seconds = 10;
        if (retryDelay2Seconds <= 0) retryDelay2Seconds = 30;
        if (retryMaxAttempts <= 0) retryMaxAttempts = 3;
        if (preflightTtlSeconds <= 0) preflightTtlSeconds = 60;
        if (preflightTimeoutSeconds <= 0) preflightTimeoutSeconds = 5;
        if (loopDetectionThreshold <= 0) loopDetectionThreshold = 5;
        if (triageMaxAttempts <= 0) triageMaxAttempts = 3;
        if (webhookUrl == null) webhookUrl = "none";
        if (webhookFormat == null) webhookFormat = "generic";
        if (stepTimeoutSeconds <= 0) stepTimeoutSeconds = 30;
        if (maxTurnToolCalls <= 0) maxTurnToolCalls = 50;
        if (maxTurnWallMinutes <= 0) maxTurnWallMinutes = 30;
        if (contextWindow <= 0) contextWindow = 128_000;
        if (!Double.isFinite(compactionThreshold) || compactionThreshold < 0) compactionThreshold = 0.0;
        if (compactionThreshold > 1.0) compactionThreshold = 1.0;
    }

    /** Backwards-compatible constructor: default context window and 70% threshold. */
    public EngineConfig(long retryDelay1Seconds, long retryDelay2Seconds, int retryMaxAttempts,
                        boolean preflightEnabled, long preflightTtlSeconds, long preflightTimeoutSeconds,
                        boolean preflightDnsEnabled, boolean preflightHttpCheckEnabled,
                        int loopDetectionThreshold, boolean triageEnabled, int triageMaxAttempts,
                        boolean webhookEnabled, String webhookUrl, String webhookFormat,
                        long stepTimeoutSeconds, int maxTurnToolCalls, long maxTurnTokens,
                        long maxTurnWallMinutes) {
        this(retryDelay1Seconds, retryDelay2Seconds, retryMaxAttempts,
                preflightEnabled, preflightTtlSeconds, preflightTimeoutSeconds,
                preflightDnsEnabled, preflightHttpCheckEnabled,
                loopDetectionThreshold, triageEnabled, triageMaxAttempts,
                webhookEnabled, webhookUrl, webhookFormat,
                stepTimeoutSeconds, maxTurnToolCalls, maxTurnTokens, maxTurnWallMinutes,
                128_000, 0.7);
    }

    public static EngineConfig defaults() {
        return new EngineConfig(
                10, 30, 3,
                true, 60, 5, true, true,
                5,
                false, 3,
                false, "none", "generic",
                30, 50, 0, 30,
                128_000, 0.7
        );
    }
}



    private final Stores stores;
    private final ExtensionPorts extensionPorts;
    public final de.augmentia.oc.engine.runtime.guardrail.GuardrailRegistry guardrailRegistry = new de.augmentia.oc.engine.runtime.guardrail.GuardrailRegistry();
    private final Clock clock;
    public de.augmentia.oc.engine.core.port.world.ToolTokenService toolTokenService =
            de.augmentia.oc.engine.core.port.world.ToolTokenService.disabled();
    private final SessionService sessionService;
    private final de.augmentia.oc.engine.runtime.execution.TurnPersistence turnPersistence;
    private final Coordinator coordinator;
    /**
     * Sessions executed through the direct claim-based {@link #runPrompt}
     * path. The coordinator only knows about doorbell-driven executions, so
     * without this set {@link #isActive(SessionId)} reports false while a
     * workflow run is still executing in this JVM.
     */
    private final java.util.Set<de.augmentia.oc.engine.core.model.SessionId> directExecutions =
            java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final StorageConfig storageConfig;
    private final boolean recoveryEnabled;
    private final de.augmentia.oc.engine.core.contract.provider.ProviderAdapter provider;
    private final EngineConfig engineConfig;
    private final de.augmentia.oc.engine.runtime.resilience.RetryPolicy retryPolicy;
    private final de.augmentia.oc.engine.runtime.resilience.LoopDetector loopDetector;
    private final de.augmentia.oc.engine.runtime.resilience.TriageService triageService;
    private final de.augmentia.oc.engine.runtime.resilience.PreflightChecker preflightChecker;
    private final de.augmentia.oc.engine.runtime.resilience.WebhookAlerter webhookAlerter;
    private volatile de.augmentia.oc.engine.core.port.runtime.MetricsPort metrics =
            new de.augmentia.oc.engine.core.noop.InMemoryMetrics();
    private volatile de.augmentia.oc.engine.core.port.store.HumanTaskStore humanTasks =
            de.augmentia.oc.engine.core.noop.NoOpHumanTasks.INSTANCE;
    private volatile de.augmentia.oc.engine.runtime.hitl.HitlChannels hitlChannels =
            de.augmentia.oc.engine.runtime.hitl.HitlChannels.empty();
    private final EventPublisher eventPublisher;
    private final AgentResolver agentResolver;
    private final TracerProvider tracerProvider;
    private final java.util.concurrent.ConcurrentHashMap<String, AgentConfig> agentRegistry =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final de.augmentia.oc.engine.runtime.compaction.CompactionService compactionService;
    private volatile de.augmentia.oc.engine.runtime.context.ContextBuilder contextBuilder;
    private volatile de.augmentia.oc.engine.runtime.step.Step step;
    private final de.augmentia.oc.engine.runtime.workflow.WorkflowStepProvider workflowStepProvider;
    private volatile de.augmentia.oc.engine.core.contract.tool.ToolSnapshot toolSnapshot;
    private volatile java.util.function.Function<java.nio.file.Path, de.augmentia.oc.engine.core.contract.tool.ToolSnapshot> toolSnapshotFactory;
    private volatile java.util.function.Function<java.nio.file.Path, de.augmentia.oc.engine.runtime.context.ContextBuilder> contextBuilderForWorkspaceFactory;
    public de.augmentia.oc.engine.core.contract.tool.ToolSnapshot globalToolSnapshot() {
        return toolSnapshot;
    }

    /**
     * Replaces the process-wide tool snapshot, e.g. after the host reloaded
     * skills or permissions. Workflow agent nodes read this snapshot.
     */
    public void setGlobalToolSnapshot(
            de.augmentia.oc.engine.core.contract.tool.ToolSnapshot snapshot) {
        if (snapshot != null) this.toolSnapshot = snapshot;
    }

    /** Replaces the context builder after a host configuration reload. */
    public void setContextBuilder(de.augmentia.oc.engine.runtime.context.ContextBuilder builder) {
        if (builder != null) this.contextBuilder = builder;
    }

    /**
     * Replaces the step runner. Workflow agents must execute tools through the
     * host runtime, otherwise they see the host tool list but the core
     * engine's empty skill/MCP snapshot.
     */
    public void setStep(de.augmentia.oc.engine.runtime.step.Step newStep) {
        if (newStep != null) this.step = newStep;
    }

    /**
     * Builds a tool snapshot rooted at the given workspace, reusing the engine's
     * process runner, HTTP transport and tool registrar. Used by workflow runs
     * to give agent nodes a workspace-scoped tool set (P7.1).
     *
     * <p>If {@code workspace} is null or blank, the global snapshot is returned.</p>
     */
    public de.augmentia.oc.engine.core.contract.tool.ToolSnapshot toolSnapshotForWorkspace(java.nio.file.Path workspace) {
        if (workspace == null) return toolSnapshot;
        if (toolSnapshotFactory != null) {
            try {
                de.augmentia.oc.engine.core.contract.tool.ToolSnapshot ts = toolSnapshotFactory.apply(workspace.toAbsolutePath().normalize());
                if (ts != null) return ts;
            } catch (RuntimeException ignored) {}
        }
        return toolSnapshot;
    }

    public ExtensionPorts extensionPorts() {
        return extensionPorts;
    }

    public de.augmentia.oc.engine.core.port.store.ProvenanceStore provenanceStore() {
        return extensionPorts.provenance();
    }

    public de.augmentia.oc.engine.core.port.store.MemoryStore memoryStore() {
        return extensionPorts.memory();
    }

    /** Resolve guardrail names from agent config to a Hooks instance. */
    public de.augmentia.oc.engine.core.contract.tool.Hooks guardrailsFor(
            java.util.List<String> inputNames, java.util.List<String> outputNames) {
        java.util.List<String> all = new java.util.ArrayList<>();
        if (inputNames != null) all.addAll(inputNames);
        if (outputNames != null) all.addAll(outputNames);
        return new de.augmentia.oc.engine.runtime.guardrail.GuardrailHooksAdapter(guardrailRegistry, all);
    }

    public de.augmentia.oc.engine.core.port.runtime.DecisionModel decisionModel() {
        return extensionPorts.decision();
    }

    public de.augmentia.oc.engine.core.contract.permission.DataPolicy dataPolicy() {
        return extensionPorts.dataPolicy();
    }

    /**
     * Optional helper: classify the relation of a new prompt to a running
     * session using the configured decision model. Returns
     * {@link de.augmentia.oc.engine.core.model.PromptRelation#UNKNOWN} when no
     * decision model is configured or the call fails (fail-open).
     */
    public de.augmentia.oc.engine.core.model.PromptRelation classifyPromptRelation(
            de.augmentia.oc.engine.core.model.SessionId session, String text) {
        return classifyPromptRelationDetailed(session, text).relation();
    }

    /**
     * Detailed variant of {@link #classifyPromptRelation}: returns the relation
     * plus the model confidence. Fail-open: UNKNOWN with confidence 0.
     */
    public PromptRelationResult classifyPromptRelationDetailed(
            de.augmentia.oc.engine.core.model.SessionId session, String text) {
        de.augmentia.oc.engine.core.port.runtime.DecisionModel dm = decisionModel();
        if (dm == null || !dm.isAvailable()) {
            return PromptRelationResult.unknown();
        }
        try {
            de.augmentia.oc.engine.core.model.DecisionResult r = dm.decide(
                    new de.augmentia.oc.engine.core.model.DecisionRequest(
                            "prompt_relation",
                            "Classify the relation of the new prompt to the running task.",
                            java.util.List.of(),
                            text == null ? "" : text,
                            PROMPT_RELATION_OPTIONS));
            String a = r.answer() == null ? "" : r.answer().trim().toUpperCase();
            try {
                return new PromptRelationResult(
                        de.augmentia.oc.engine.core.model.PromptRelation.valueOf(a), r.confidence());
            } catch (IllegalArgumentException ignored) {
                return PromptRelationResult.unknown();
            }
        } catch (RuntimeException e) {
            return PromptRelationResult.unknown();
        }
    }

    /** Choice options for the prompt-relation decision (TypeSafe/Flide/Ollama). */
    private static final java.util.Map<String, Object> PROMPT_RELATION_OPTIONS = java.util.Map.of(
            "type", "choice",
            "options", java.util.Map.of(
                    "SUPPLEMENT", "The new prompt adds to the running task.",
                    "CORRECTION", "The new prompt corrects the running task.",
                    "INDEPENDENT", "The new prompt is independent and should be queued.",
                    "CANCEL", "The new prompt cancels the running task.",
                    "STATUS", "The new prompt asks for a status update."));

    /** Relation plus model confidence (0 when unknown/unavailable). */
    public record PromptRelationResult(
            de.augmentia.oc.engine.core.model.PromptRelation relation, double confidence) {
        public PromptRelationResult {
            if (relation == null) relation = de.augmentia.oc.engine.core.model.PromptRelation.UNKNOWN;
            if (confidence < 0) confidence = 0;
        }

        public static PromptRelationResult unknown() {
            return new PromptRelationResult(
                    de.augmentia.oc.engine.core.model.PromptRelation.UNKNOWN, 0.0);
        }
    }

    /** Interrupts the active execution of a session, if any (I-03-05). */
    public boolean interrupt(de.augmentia.oc.engine.core.model.SessionId session) {
        return coordinator.interrupt(session);
    }
    private final de.augmentia.oc.engine.core.contract.provider.ModelInfo modelInfo;
    private int workflowMaxSteps = 100;
    private int workflowNodeMaxRepetitions = 13;
    private de.augmentia.oc.engine.runtime.resilience.PreflightChecker.PreflightContext preflightContext;

    /** Loop mode of a single {@link #runPrompt} invocation. */
    private enum LoopMode { AGENT, WORKFLOW }
    /**
     * Hook for interactive turn boundaries: asks the user a yes/no question
     * ("continue working?") and returns the answer. Implemented by the outer
     * engine via the {@code question} tool; never set in framework-neutral
     * mode, where the soft boundary then simply stops the turn.
     */
    private java.util.function.BiFunction<SessionId, String, Boolean> questionAsker;

    /** Registers the interactive continue-question hook. */
    public void setQuestionAsker(java.util.function.BiFunction<SessionId, String, Boolean> asker) {
        this.questionAsker = asker;
    }

    /** Asks the user whether to keep going; defaults to "no" when no hook is wired. */
    private boolean askContinue(SessionId session, int stepNo) {
        if (questionAsker == null) return false;
        try {
            Boolean answer = questionAsker.apply(session,
                    "The step limit (" + stepNo + " steps) has been reached. Should the agent continue? (yes/no)");
            return Boolean.TRUE.equals(answer);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private QocEngine(Stores stores, ExtensionPorts extensionPorts, StorageConfig storageConfig, Clock clock,
                      SessionService sessionService, Coordinator coordinator,
                      boolean recoveryEnabled,
                      de.augmentia.oc.engine.core.contract.provider.ProviderAdapter provider,
                      EngineConfig engineConfig,
                      de.augmentia.oc.engine.runtime.resilience.RetryPolicy retryPolicy,
                      de.augmentia.oc.engine.runtime.resilience.LoopDetector loopDetector,
                      de.augmentia.oc.engine.runtime.resilience.TriageService triageService,
                      de.augmentia.oc.engine.runtime.resilience.PreflightChecker preflightChecker,
                      de.augmentia.oc.engine.runtime.resilience.WebhookAlerter webhookAlerter,
                      EventPublisher eventPublisher,
                      AgentResolver agentResolver,
                      TracerProvider tracerProvider,
                      de.augmentia.oc.engine.runtime.compaction.CompactionService compactionService,
                      de.augmentia.oc.engine.runtime.context.ContextBuilder contextBuilder,
                      de.augmentia.oc.engine.runtime.step.Step step,
                      de.augmentia.oc.engine.runtime.workflow.WorkflowStepProvider workflowStepProvider,
                      de.augmentia.oc.engine.core.contract.tool.ToolSnapshot toolSnapshot,
                      de.augmentia.oc.engine.core.contract.provider.ModelInfo modelInfo) {
        this.stores = stores;
        this.extensionPorts = extensionPorts == null ? ExtensionPorts.defaults() : extensionPorts;
        this.storageConfig = storageConfig;
        this.clock = clock;
        this.sessionService = sessionService;
        this.turnPersistence = new de.augmentia.oc.engine.runtime.execution.TurnPersistence(
                stores.conversation(), clock);
        this.coordinator = coordinator;
        this.recoveryEnabled = recoveryEnabled;
        this.provider = provider;
        this.engineConfig = engineConfig == null ? EngineConfig.defaults() : engineConfig;
        this.retryPolicy = retryPolicy == null ? new de.augmentia.oc.engine.runtime.resilience.RetryPolicy.Default() : retryPolicy;
        this.loopDetector = loopDetector == null ? new de.augmentia.oc.engine.runtime.resilience.LoopDetector.Default() : loopDetector;
        this.triageService = triageService == null ? (this.engineConfig.triageEnabled() ? new de.augmentia.oc.engine.runtime.resilience.LlmTriageService(provider, new de.augmentia.oc.engine.core.model.ModelRef(de.augmentia.oc.engine.core.model.ProviderId.create(), de.augmentia.oc.engine.core.model.ModelId.create())) : new de.augmentia.oc.engine.runtime.resilience.NoOpTriageService()) : triageService;
        this.preflightChecker = preflightChecker;
        this.webhookAlerter = webhookAlerter == null ? new de.augmentia.oc.engine.runtime.resilience.WebhookAlerter.Default(this.engineConfig.webhookUrl(), this.engineConfig.webhookFormat()) : webhookAlerter;
        this.eventPublisher = eventPublisher == null ? EventPublisher.noop() : eventPublisher;
        this.agentResolver = agentResolver == null ? AgentResolver.noop() : agentResolver;
        this.tracerProvider = tracerProvider == null ? TracerProvider.noop() : tracerProvider;
        this.compactionService = compactionService;
        this.contextBuilder = contextBuilder;
        this.step = step;
        this.workflowStepProvider = workflowStepProvider;
        this.toolSnapshot = toolSnapshot;
        this.modelInfo = modelInfo;
    }

    private static java.util.List<de.augmentia.oc.engine.core.wiring.ToolContributor> defaultContributors() {
        java.util.List<de.augmentia.oc.engine.core.wiring.ToolContributor> result = new java.util.ArrayList<>();
        result.add(new de.augmentia.oc.engine.runtime.tool.contrib.CoreToolContributor());
        try {
            ClassLoader loader = Thread.currentThread().getContextClassLoader();
            if (loader == null) {
                loader = de.augmentia.oc.engine.core.wiring.ToolContributor.class.getClassLoader();
            }
            java.util.ServiceLoader.load(
                    de.augmentia.oc.engine.core.wiring.ToolContributor.class,
                    loader)
                    .forEach(provider -> {
                        try {
                            result.add(provider);
                        } catch (RuntimeException ignored) {
                            // Addon discovery must not break engine startup.
                        }
                    });
        } catch (RuntimeException ignored) {
            // Ignore ServiceLoader failures; core contributor remains available.
        }
        return java.util.List.copyOf(result);
    }

    /**
     * Creates a QocEngine with the given storage configuration.
     */
    public static QocEngine create(Stores stores, StorageConfig config, Clock clock,
                                  boolean recoveryEnabled) {
        return create(stores, config, clock, recoveryEnabled, null);
    }

    /**
     * Creates a QocEngine with an optional provider adapter for LLM calls.
     */
    public static QocEngine create(Stores stores, StorageConfig config, Clock clock,
                                  boolean recoveryEnabled,
                                  de.augmentia.oc.engine.core.contract.provider.ProviderAdapter provider) {
        return create(stores, config, clock, recoveryEnabled, provider,
                EngineConfig.defaults(),
                EventPublisher.noop(), AgentResolver.noop(), TracerProvider.noop());
    }

    public static QocEngine create(Stores stores, StorageConfig config, Clock clock,
                                  boolean recoveryEnabled,
                                  de.augmentia.oc.engine.core.contract.provider.ProviderAdapter provider,
                                  EngineConfig engineConfig,
                                  EventPublisher eventPublisher,
                                  AgentResolver agentResolver,
                                  TracerProvider tracerProvider) {
        return create(stores, config, clock, recoveryEnabled, provider, engineConfig,
                eventPublisher, agentResolver, tracerProvider,
                de.augmentia.oc.engine.core.wiring.ToolDependencies.none());
    }

    /**
     * Creates a QocEngine with an optional provider adapter for LLM calls.
     */
    public static QocEngine create(Stores stores, StorageConfig config, Clock clock,
                                  boolean recoveryEnabled,
                                  de.augmentia.oc.engine.core.contract.provider.ProviderAdapter provider,
                                  EngineConfig engineConfig,
                                  EventPublisher eventPublisher,
                                  AgentResolver agentResolver,
                                  TracerProvider tracerProvider,
                                  de.augmentia.oc.engine.core.wiring.ToolDependencies toolDeps,
                                  de.augmentia.oc.engine.core.wiring.ExtensionPorts extensionPorts) {
        return create(stores, config, clock, recoveryEnabled, provider, engineConfig,
                eventPublisher, agentResolver, tracerProvider, toolDeps, extensionPorts, null, null,
                (java.util.function.Function<java.nio.file.Path, de.augmentia.oc.engine.core.contract.tool.ToolSnapshot>) null);
    }

    public static QocEngine create(Stores stores, StorageConfig config, Clock clock,
                                  boolean recoveryEnabled,
                                  de.augmentia.oc.engine.core.contract.provider.ProviderAdapter provider,
                                  EngineConfig engineConfig,
                                  EventPublisher eventPublisher,
                                  AgentResolver agentResolver,
                                  TracerProvider tracerProvider,
                                  de.augmentia.oc.engine.core.wiring.ToolDependencies toolDeps,
                                  de.augmentia.oc.engine.core.wiring.ExtensionPorts extensionPorts,
                                  java.util.List<de.augmentia.oc.engine.core.wiring.ToolContributor> contributors) {
        return create(stores, config, clock, recoveryEnabled, provider, engineConfig,
                eventPublisher, agentResolver, tracerProvider, toolDeps, extensionPorts, contributors,
                null, (java.util.function.Function<java.nio.file.Path, de.augmentia.oc.engine.core.contract.tool.ToolSnapshot>) null);
    }

    public static QocEngine create(Stores stores, StorageConfig config, Clock clock,
                                  boolean recoveryEnabled,
                                  de.augmentia.oc.engine.core.contract.provider.ProviderAdapter provider,
                                  EngineConfig engineConfig,
                                  EventPublisher eventPublisher,
                                  AgentResolver agentResolver,
                                  TracerProvider tracerProvider,
                                  de.augmentia.oc.engine.core.wiring.ToolDependencies toolDeps,
                                  de.augmentia.oc.engine.core.wiring.ExtensionPorts extensionPorts,
                                  java.util.List<de.augmentia.oc.engine.core.wiring.ToolContributor> contributors,
                                  de.augmentia.oc.engine.runtime.context.ContextBuilder contextBuilder) {
        return create(stores, config, clock, recoveryEnabled, provider, engineConfig,
                eventPublisher, agentResolver, tracerProvider, toolDeps, extensionPorts, contributors, contextBuilder,
                (java.util.function.Function<java.nio.file.Path, de.augmentia.oc.engine.core.contract.tool.ToolSnapshot>) null);
    }

    public static QocEngine create(Stores stores, StorageConfig config, Clock clock,
                                  boolean recoveryEnabled,
                                  de.augmentia.oc.engine.core.contract.provider.ProviderAdapter provider,
                                  EngineConfig engineConfig,
                                  EventPublisher eventPublisher,
                                  AgentResolver agentResolver,
                                  TracerProvider tracerProvider,
                                  de.augmentia.oc.engine.core.wiring.ToolDependencies toolDeps,
                                  de.augmentia.oc.engine.core.wiring.ExtensionPorts extensionPorts,
                                  java.util.List<de.augmentia.oc.engine.core.wiring.ToolContributor> contributors,
                                  de.augmentia.oc.engine.runtime.context.ContextBuilder contextBuilder,
                                  java.util.function.Function<java.nio.file.Path, de.augmentia.oc.engine.core.contract.tool.ToolSnapshot> toolSnapshotFactory) {
        if (stores == null) throw new IllegalArgumentException("stores must not be null");
        if (clock == null) throw new IllegalArgumentException("clock must not be null");
        Clock c = clock;
        StorageConfig cfg = config == null ? new StorageConfig(StorageKind.MEMORY) : config;

        SessionService sessionService = new SessionService(stores.journal(), stores.sessions(),
                session -> { /* no-op SessionWake */ }, stores.sessions()::removeInbox);
        sessionService.setDecisionModel(extensionPorts == null ? null : extensionPorts.decision());

        ExecutionRunner runner = (session, execution, scope) -> new de.augmentia.oc.engine.runtime.execution.ExecutionOutcome.Succeeded();

        Coordinator coordinator = new Coordinator(stores.claims(), stores.journal(), c, runner);

        // CompactionService (optional — requires provider)
        de.augmentia.oc.engine.runtime.compaction.CompactionService compService = null;
        if (provider != null) {
            de.augmentia.oc.engine.runtime.compaction.Compaction compaction =
                    new de.augmentia.oc.engine.runtime.compaction.Compaction(stores.journal(), provider);
            compService = new de.augmentia.oc.engine.runtime.compaction.CompactionService(
                    stores.journal(), stores.conversation(), stores.instructions(),
                    compaction, c, provider);
        }

        EngineConfig cfg2 = engineConfig == null ? EngineConfig.defaults() : engineConfig;

        // Resilience components
        de.augmentia.oc.engine.runtime.resilience.RetryPolicy rPolicy =
                new de.augmentia.oc.engine.runtime.resilience.RetryPolicy.Default();
        de.augmentia.oc.engine.runtime.resilience.LoopDetector lDetector =
                new de.augmentia.oc.engine.runtime.resilience.LoopDetector.Default();
        de.augmentia.oc.engine.runtime.resilience.TriageService triageSvc =
                cfg2.triageEnabled()
                        ? new de.augmentia.oc.engine.runtime.resilience.LlmTriageService(provider,
                                new de.augmentia.oc.engine.core.model.ModelRef(
                                        de.augmentia.oc.engine.core.model.ProviderId.create(),
                                        de.augmentia.oc.engine.core.model.ModelId.create()))
                        : new de.augmentia.oc.engine.runtime.resilience.NoOpTriageService();
        de.augmentia.oc.engine.runtime.resilience.PreflightChecker preflightChk =
                cfg2.preflightEnabled()
                        ? new de.augmentia.oc.engine.runtime.resilience.DefaultPreflightChecker(
                                java.net.http.HttpClient.newBuilder()
                                        .connectTimeout(java.time.Duration.ofSeconds(Math.max(1, cfg2.preflightTimeoutSeconds())))
                                        .build(),
                                java.time.Duration.ofSeconds(Math.max(1, cfg2.preflightTimeoutSeconds())),
                                java.time.Duration.ofSeconds(Math.max(0, cfg2.preflightTtlSeconds())),
                                cfg2.preflightDnsEnabled(), cfg2.preflightHttpCheckEnabled())
                        : null;
        de.augmentia.oc.engine.runtime.resilience.WebhookAlerter webhookAlt =
                new de.augmentia.oc.engine.runtime.resilience.WebhookAlerter.Default(cfg2.webhookUrl(), cfg2.webhookFormat());

        // Wrap resilience components with the optional DecisionModel (fail-open).
        de.augmentia.oc.engine.core.port.runtime.DecisionModel dm =
                extensionPorts == null ? null : extensionPorts.decision();
        de.augmentia.oc.engine.runtime.resilience.DecisionSupport decisionSupport = null;
        for (de.augmentia.oc.engine.runtime.resilience.DecisionSupport candidate
                : java.util.ServiceLoader.load(de.augmentia.oc.engine.runtime.resilience.DecisionSupport.class)) {
            if (candidate != null && candidate.enabled()) {
                decisionSupport = candidate;
                break;
            }
        }
        if (decisionSupport != null) {
            lDetector = decisionSupport.wrapLoop(lDetector, dm);
            triageSvc = decisionSupport.wrapTriage(triageSvc, dm);
        }

        // ContextBuilder (without security — least-privilege defaults)
        de.augmentia.oc.engine.runtime.context.ContextBuilder cb;
        if (contextBuilder != null) {
            cb = contextBuilder;
        } else {
            de.augmentia.oc.engine.runtime.skill.SkillCatalog skillCatalog =
                    de.augmentia.oc.engine.runtime.skill.SkillCatalog.empty();
            de.augmentia.oc.engine.core.port.world.InstructionLoader instructionLoader =
                    de.augmentia.oc.engine.core.port.world.InstructionLoader.none();
            cb = new de.augmentia.oc.engine.runtime.context.ContextBuilder(
                    stores.conversation(), skillCatalog, instructionLoader,
                    de.augmentia.oc.engine.core.model.Option.none(),
                    de.augmentia.oc.engine.runtime.skill.SkillFilterOptions.defaults(),
                    de.augmentia.oc.engine.runtime.context.ContextBuilder.leastPrivilegeDefaults());
        }
        cb.setDecisionModel(dm);

        // ToolRegistry with basic file tools (without security/permission checks)
        java.nio.file.Path workspacePath = (toolDeps != null && toolDeps.workspacePath() != null)
                ? toolDeps.workspacePath()
                : java.nio.file.Path.of(".").toAbsolutePath().normalize();

        de.augmentia.oc.engine.core.contract.permission.PermissionGate noOpGate = request -> {};

        de.augmentia.oc.engine.runtime.tool.registry.ToolRegistry registry =
                new de.augmentia.oc.engine.runtime.tool.registry.ToolRegistry();

        de.augmentia.oc.engine.core.wiring.ToolDependencies safeToolDeps =
                toolDeps == null
                        ? de.augmentia.oc.engine.core.wiring.ToolDependencies.none()
                        : toolDeps;
        de.augmentia.oc.engine.core.wiring.ExtensionPorts safeExtensionPorts =
                extensionPorts == null
                        ? de.augmentia.oc.engine.core.wiring.ExtensionPorts.defaults()
                        : extensionPorts;

        de.augmentia.oc.engine.core.wiring.ToolContributorContext contributorContext =
                new de.augmentia.oc.engine.core.wiring.ToolContributorContext(
                        stores, safeToolDeps, safeExtensionPorts, workspacePath, noOpGate);

        java.util.List<de.augmentia.oc.engine.core.wiring.ToolContributor> activeContributors =
                contributors == null
                        ? defaultContributors()
                        : contributors;
        for (de.augmentia.oc.engine.core.wiring.ToolContributor contributor : activeContributors) {
            try {
                contributor.register(contributorContext, registry::register);
            } catch (RuntimeException ignored) {
                // A single broken addon must not prevent engine startup.
            }
        }


        // Allow external callers to register additional tools (e.g. MCP tools) before snapshot.
        if (toolDeps != null && toolDeps.toolRegistrar() != null) {
            toolDeps.toolRegistrar().register(registry::register);
        }

        java.util.List<de.augmentia.oc.engine.core.model.Rule> allowAll = java.util.List.of(
                new de.augmentia.oc.engine.core.model.Rule("*", "*", de.augmentia.oc.engine.core.model.Effect.ALLOW));
        de.augmentia.oc.engine.core.contract.tool.ToolSnapshot ts = registry.snapshot(allowAll);

        // Step (with provider, if available)
        de.augmentia.oc.engine.runtime.step.Step st = null;
        if (provider != null) {
            de.augmentia.oc.engine.core.contract.tool.Hooks noopHooks = new de.augmentia.oc.engine.core.contract.tool.Hooks() {
                public de.augmentia.oc.engine.core.contract.tool.ToolCall beforeToolCall(
                        de.augmentia.oc.engine.core.contract.tool.ToolContext context,
                        de.augmentia.oc.engine.core.contract.tool.ToolCall call) { return call; }
                public de.augmentia.oc.engine.core.contract.tool.ToolResult afterToolCall(
                        de.augmentia.oc.engine.core.contract.tool.ToolContext context,
                        de.augmentia.oc.engine.core.contract.tool.ToolResult result) { return result; }
            };
            de.augmentia.oc.engine.runtime.tool.runtime.ToolRuntime toolRuntime =
                    new de.augmentia.oc.engine.runtime.tool.runtime.ToolRuntime(
                            ts, de.augmentia.oc.engine.runtime.tool.runtime.ToolAuthorizer.defaultAuthorizer(),
                            request -> { /* no-op permission gate */ },
                            noopHooks, stores.toolOutputs(), stores.toolCache(), 30);
            st = new de.augmentia.oc.engine.runtime.step.Step(provider, toolRuntime);
        }

        // ModelInfo (default)
        de.augmentia.oc.engine.core.contract.provider.ModelInfo mi = new de.augmentia.oc.engine.core.contract.provider.ModelInfo(
                de.augmentia.oc.engine.core.model.ModelId.create(),
                de.augmentia.oc.engine.core.model.ProviderId.create(),
                java.util.List.of(),
                new de.augmentia.oc.engine.core.contract.provider.ModelInfo.ModelLimits(cfg2.contextWindow(), 4096),
                new de.augmentia.oc.engine.core.contract.provider.ModelInfo.CostModel(
                        de.augmentia.oc.engine.core.model.Money.zero(),
                        de.augmentia.oc.engine.core.model.Money.zero(),
                        de.augmentia.oc.engine.core.model.Money.zero(),
                        de.augmentia.oc.engine.core.model.Money.zero()),
                new de.augmentia.oc.engine.core.contract.provider.ModelInfo.ModelCapabilities(
                        java.util.List.of(), java.util.List.of()),
                de.augmentia.oc.engine.core.model.Option.none(),
                de.augmentia.oc.engine.core.model.Option.none());

        de.augmentia.oc.engine.runtime.QocEngine result = new QocEngine(stores, extensionPorts, cfg, c, sessionService, coordinator, recoveryEnabled, provider,
                cfg2,
                rPolicy, lDetector, triageSvc, preflightChk, webhookAlt,
                eventPublisher, agentResolver, tracerProvider, compService, cb, st, null, ts, mi);
        if (toolSnapshotFactory != null) result.setToolSnapshotFactory(toolSnapshotFactory);
        return result;
    }

    /**
     * Convenience overload without explicit extension ports (all no-op).
     */
    public static QocEngine create(Stores stores, StorageConfig config, Clock clock,
                                  boolean recoveryEnabled,
                                  de.augmentia.oc.engine.core.contract.provider.ProviderAdapter provider,
                                  EngineConfig engineConfig,
                                  EventPublisher eventPublisher,
                                  AgentResolver agentResolver,
                                  TracerProvider tracerProvider,
                                  de.augmentia.oc.engine.core.wiring.ToolDependencies toolDeps) {
        return create(stores, config, clock, recoveryEnabled, provider, engineConfig,
                eventPublisher, agentResolver, tracerProvider, toolDeps,
                de.augmentia.oc.engine.core.wiring.ExtensionPorts.defaults());
    }

    // --- Public API ---

    /** Configures the step budget for workflow-mode loops. */
    public void setWorkflowMaxSteps(int workflowMaxSteps) {
        this.workflowMaxSteps = Math.max(1, workflowMaxSteps);
    }

    public int workflowNodeMaxRepetitions() {
        return workflowNodeMaxRepetitions;
    }

    public void setWorkflowNodeMaxRepetitions(int workflowNodeMaxRepetitions) {
        this.workflowNodeMaxRepetitions = Math.max(1, workflowNodeMaxRepetitions);
    }

    /**
     * Supplies the provider/database context for pre-flight checks. The outer
     * Quarkus engine owns the settings; a standalone engine keeps the neutral
     * fallback context.
     */
    public void setPreflightContext(
            de.augmentia.oc.engine.runtime.resilience.PreflightChecker.PreflightContext preflightContext) {
        this.preflightContext = preflightContext;
    }

    /** True while this JVM is actively executing the session. */
    public boolean isActive(SessionId session) {
        return session != null && (coordinator.active(session) || directExecutions.contains(session));
    }

    public Stores stores() { return stores; }
    public StorageConfig storageConfig() { return storageConfig; }
    public Clock clock() { return clock; }
    public de.augmentia.oc.engine.core.port.runtime.ExecutionControlPort executionControl() {
        return coordinator;
    }

    public de.augmentia.oc.engine.core.port.store.HumanTaskStore humanTasks() {
        return humanTasks;
    }

    public void setHumanTasks(de.augmentia.oc.engine.core.port.store.HumanTaskStore store) {
        if (store != null) this.humanTasks = store;
    }

    public de.augmentia.oc.engine.runtime.hitl.HitlChannels hitlChannels() {
        return hitlChannels;
    }

    public void setHitlChannels(de.augmentia.oc.engine.runtime.hitl.HitlChannels channels) {
        if (channels != null) this.hitlChannels = channels;
    }
    public de.augmentia.oc.engine.core.contract.provider.ProviderAdapter provider() { return provider; }
    public de.augmentia.oc.engine.runtime.compaction.CompactionService compactionService() { return compactionService; }
    public de.augmentia.oc.engine.runtime.context.ContextBuilder contextBuilder() { return contextBuilder; }
    public de.augmentia.oc.engine.runtime.step.Step step() { return step; }
    public de.augmentia.oc.engine.runtime.workflow.WorkflowStepProvider workflowStepProvider() { return workflowStepProvider; }
    public EventPublisher eventPublisher() { return eventPublisher; }
    public AgentResolver agentResolver() { return agentResolver; }
    public TracerProvider tracerProvider() { return tracerProvider; }

    private static MemoryScope memoryScope(SessionInfo info) {
        if (info == null || info.location() == null) {
            return MemoryScope.global();
        }
        // No-auth/local sessions have no owner but still use a stable
        // workspace scope rather than the shared legacy global scope.
        String owner = info.ownerId() == null ? "" : info.ownerId();
        return MemoryScope.workspace(info.location().directory(), owner);
    }

    public SessionId createSession(String agentName, String user, String mode) {
        return createSession(agentName, user, mode, null, null);
    }

    public SessionId createSession(String agentName, String user, String mode, SessionId parent) {
        return createSession(agentName, user, mode, parent, null);
    }

    public SessionId createSession(String agentName, String user, String mode, java.nio.file.Path directory) {
        return createSession(agentName, user, mode, null, directory);
    }

    /**
     * Creates a session. A non-null {@code parent} encodes the parent in the
     * child's {@link SessionId} so crash recovery can recognise the child
     * without an extra in-memory registry. A non-null {@code directory} sets
     * the session location (used for AGENTS.md/skill discovery); otherwise the
     * current working directory is used.
     */
    public SessionId createSession(String agentName, String user, String mode, SessionId parent, java.nio.file.Path directory) {
        String normalizedUser = (user == null || user.isBlank()) ? "anonymous" : user.trim();
        String normalizedMode = (mode == null || mode.isBlank()) ? "workspace" : mode.trim().toLowerCase();
        AgentId agent;
        try {
            agent = AgentId.parse(agentName == null || agentName.isBlank() ? "build" : agentName);
        } catch (IllegalArgumentException e) {
            agent = AgentId.create();
        }
        java.nio.file.Path dir = (directory == null)
                ? java.nio.file.Path.of(".").toAbsolutePath().normalize()
                : directory.toAbsolutePath().normalize();
        Location location = new Location(dir, ProjectId.create(), Option.none());
        Instant now = clock.now();
        SessionId id = sessionService.create(location, agent, Option.none(), now, parent);
        SessionInfo info = new SessionInfo(id, location.projectId(), location,
                (agentName == null ? "session" : agentName) + " " + now,
                agent, Option.none(), List.of(), de.augmentia.oc.engine.core.model.Money.zero(),
                de.augmentia.oc.engine.core.model.TokenCount.zero(), now, now,
                Option.none(), Option.none(), 0, Option.none(), normalizedUser);
        stores.sessions().put(info);
        return id;
    }

    /**
     * Compacts a session's conversation to a single result message: deletes all
     * messages at or after {@code startSeq} and inserts one assistant message
     * carrying {@code result}. Used by context agents to drop intermediate
     * tool calls from the (shared) workflow session.
     */
    public Seq nextSeq(SessionId session) {
        if (session == null) return null;
        try {
            return stores.conversation().nextSeq(session);
        } catch (RuntimeException e) {
            return null;
        }
    }

    public void compactSessionToResult(SessionId session, Seq startSeq, String result) {
        if (session == null || startSeq == null) return;
        de.augmentia.oc.engine.core.model.AgentId agent = null;
        de.augmentia.oc.engine.core.model.ModelRef modelRef = null;
        try {
            de.augmentia.oc.engine.core.model.Option<SessionInfo> info = stores.sessions().info(session);
            if (info.isPresent()) {
                agent = info.orElseThrow().agent();
                if (info.orElseThrow().model().isPresent()) modelRef = info.orElseThrow().model().orElseThrow();
            }
        } catch (RuntimeException ignored) {}
        if (agent == null) agent = de.augmentia.oc.engine.core.model.AgentId.create();
        if (modelRef == null) modelRef = new de.augmentia.oc.engine.core.model.ModelRef(
                de.augmentia.oc.engine.core.model.ProviderId.create(),
                de.augmentia.oc.engine.core.model.ModelId.create());
        try {
            stores.conversation().deleteFrom(session, startSeq);
        } catch (RuntimeException ignored) {}
        try {
            Seq seq = stores.conversation().nextSeq(session);
            stores.conversation().insert(session, seq,
                    new de.augmentia.oc.engine.core.model.Message.AssistantMessage(
                            de.augmentia.oc.engine.core.model.MessageId.create(),
                            agent,
                            modelRef,
                            java.util.List.of(new de.augmentia.oc.engine.core.model.Content.TextContent(
                                    result == null ? "" : result, clock.now())),
                            de.augmentia.oc.engine.core.model.Option.none(),
                            de.augmentia.oc.engine.core.model.Option.none(),
                            de.augmentia.oc.engine.core.model.Option.none(),
                            de.augmentia.oc.engine.core.model.Option.none(),
                            de.augmentia.oc.engine.core.model.Money.zero(),
                            de.augmentia.oc.engine.core.model.TokenCount.zero(),
                            de.augmentia.oc.engine.core.model.AssistantTime.started(clock.now())));
        } catch (RuntimeException ignored) {}
    }

    public Option<SessionInfo> session(SessionId id) {
        return stores.sessions().info(id);
    }

    public List<SessionInfo> listSessions(String user, boolean isAdmin) {
        return stores.sessions().list().stream()
                .filter(info -> isAdmin || isOwner(info, user))
                .sorted(java.util.Comparator.comparing(SessionInfo::updated).reversed())
                .limit(25)
                .toList();
    }

    public boolean deleteSession(SessionId id) {
        if (id == null) return false;
        stores.sessions().delete(id);
        return true;
    }

    /**
     * Runs a prompt in a new session — full LLM execution (analogous to
     * Quarkus Engine.runPrompt), but without security/permission checks.
     *
     * <p>Flow: create session → store prompt → build context → call Step →
     * return LLM response text.</p>
     */
    public EngineResult runPrompt(String agentName, String prompt) {
        return runPrompt(agentName, prompt, null);
    }

    /** Convenience: returns just the text. */
    public String runPromptText(String agentName, String prompt) {
        return runPrompt(agentName, prompt).text();
    }

    public void recover() {
        if (!recoveryEnabled) return;
        if (storageConfig.defaultKind() == StorageKind.MEMORY) return;
        java.util.logging.Logger log = java.util.logging.Logger.getLogger(QocEngine.class.getName());
        try {
            for (de.augmentia.oc.engine.core.model.Claim claim : stores.claims().open()) {
                de.augmentia.oc.engine.core.model.SessionId sessionId = claim.sessionId();
                if (isActive(sessionId)) continue;

                // Child sessions (subagent or workflow node) are owned by their
                // parent. Resuming them as a generic "build" session would use
                // the wrong agent and duplicate the parent's work.
                if (sessionId.isChild()) {
                    de.augmentia.oc.engine.core.model.SessionId parent =
                            sessionId.parent().orElse(null);
                    try {
                        stores.journal().append(new de.augmentia.oc.engine.core.model.EventDraft(
                                sessionId.value(), 1,
                                new de.augmentia.oc.engine.core.model.SessionEvent.ChildSessionOrphaned(
                                        sessionId, parent,
                                        "child session orphaned; parent must resume")));
                    } catch (RuntimeException ignored) {
                    }
                    stores.claims().release(sessionId);
                    log.fine("child session " + sessionId.value() + " orphaned; parent "
                            + (parent == null ? "unknown" : parent.value()) + " owns recovery");
                    continue;
                }

                if (isWorkflowSession(sessionId)) {
                    // Workflow runs are resumed by the workflow recovery
                    // service, which rebuilds the workflow context from the
                    // journal instead of starting a plain "build" prompt.
                    log.fine("Skipping workflow session during generic recovery: " + sessionId.value());
                    continue;
                }
                if (claim.resumeAttempts() >= MAX_RESUME_ATTEMPTS) {
                    try {
                        stores.journal().append(new de.augmentia.oc.engine.core.model.EventDraft(
                                sessionId.value(), 1,
                                new de.augmentia.oc.engine.core.model.SessionEvent.ExecutionFailed(
                                        sessionId, new de.augmentia.oc.engine.core.model.SessionError.Unknown(
                                                "resume", "repeatedly interrupted"))));
                    } catch (RuntimeException ignored) {
                    }
                    stores.claims().release(sessionId);
                    continue;
                }
                try {
                    stores.journal().append(new de.augmentia.oc.engine.core.model.EventDraft(
                            sessionId.value(), 1,
                            new de.augmentia.oc.engine.core.model.SessionEvent.SyntheticRaised(
                                    sessionId, de.augmentia.oc.engine.core.eval.PromptLoader.get("server-restarted"),
                                    de.augmentia.oc.engine.core.model.Option.none(),
                                    java.util.Map.of())));
                } catch (RuntimeException ignored) {
                }
                stores.claims().release(sessionId);
                try {
                    de.augmentia.oc.engine.core.model.SessionInfo info =
                            stores.sessions().info(sessionId).orElse(null);
                    String agentName = "build";
                    if (info != null) {
                        String resolved = agentResolver.nameOf(info.agent());
                        if (resolved != null && !resolved.isBlank()) {
                            agentName = resolved;
                        }
                    }
                    this.runPrompt(sessionId, agentName,
                            de.augmentia.oc.engine.core.eval.PromptLoader.get("server-restarted"),
                            agentResolver.config(agentName), false, null, null,
                            de.augmentia.oc.engine.core.model.Principal.anonymous());
                } catch (RuntimeException e) {
                    log.warning("recovery run failed for " + sessionId.value() + ": " + e.getMessage());
                }
            }
        } catch (RuntimeException e) {
            log.warning("recovery scan failed: " + e.getMessage());
        }
    }
    /**
     * A workflow session owns its recovery: the workflow runner replays
     * {@code WorkflowRun*} events and resumes with the right definition and
     * context. The generic recovery must not turn it into a normal prompt.
     */
    private boolean isWorkflowSession(de.augmentia.oc.engine.core.model.SessionId sessionId) {
        try {
            return !stores.journal()
                    .historyOfType(sessionId.value(), "WorkflowRunStarted",
                            de.augmentia.oc.engine.core.model.Seq.zero())
                    .isEmpty();
        } catch (RuntimeException e) {
            // A journal read failure must not turn a workflow session into a
            // generic chat session; skip it and let the workflow recovery
            // report the store problem.
            LOG.warning("cannot determine workflow status for " + sessionId.value()
                    + "; skipping generic recovery: " + e.getMessage());
            return true;
        }
    }

    /**
     * Prepared execution components from the outer engine. Quarkus owns the
     * real tool snapshot, permission gate, skill catalogue and model info; the
     * core engine must use those instead of building a reduced parallel set.
     */
    public record ExecutionOverrides(
            de.augmentia.oc.engine.runtime.context.AgentProfile agentProfile,
            de.augmentia.oc.engine.core.contract.provider.ModelInfo modelInfo,
            de.augmentia.oc.engine.runtime.step.Step step,
            de.augmentia.oc.engine.core.contract.tool.ToolSnapshot toolSnapshot,
            de.augmentia.oc.engine.runtime.context.ContextBuilder contextBuilder,
            de.augmentia.oc.engine.runtime.skill.SkillSelection skillSelection,
            boolean compactionEnabled,
            de.augmentia.oc.engine.core.model.Option<String> promptCacheKey
    ) {
        public ExecutionOverrides {
            if (promptCacheKey == null) promptCacheKey = de.augmentia.oc.engine.core.model.Option.none();
        }

        /** Backwards-compatible: compaction enabled by default, no cache key. */
        public ExecutionOverrides(
                de.augmentia.oc.engine.runtime.context.AgentProfile agentProfile,
                de.augmentia.oc.engine.core.contract.provider.ModelInfo modelInfo,
                de.augmentia.oc.engine.runtime.step.Step step,
                de.augmentia.oc.engine.core.contract.tool.ToolSnapshot toolSnapshot,
                de.augmentia.oc.engine.runtime.context.ContextBuilder contextBuilder,
                de.augmentia.oc.engine.runtime.skill.SkillSelection skillSelection) {
            this(agentProfile, modelInfo, step, toolSnapshot, contextBuilder,
                 skillSelection, true, de.augmentia.oc.engine.core.model.Option.none());
        }

        /** Backwards-compatible: explicit compaction flag, no cache key. */
        public ExecutionOverrides(
                de.augmentia.oc.engine.runtime.context.AgentProfile agentProfile,
                de.augmentia.oc.engine.core.contract.provider.ModelInfo modelInfo,
                de.augmentia.oc.engine.runtime.step.Step step,
                de.augmentia.oc.engine.core.contract.tool.ToolSnapshot toolSnapshot,
                de.augmentia.oc.engine.runtime.context.ContextBuilder contextBuilder,
                de.augmentia.oc.engine.runtime.skill.SkillSelection skillSelection,
                boolean compactionEnabled) {
            this(agentProfile, modelInfo, step, toolSnapshot, contextBuilder,
                 skillSelection, compactionEnabled, de.augmentia.oc.engine.core.model.Option.none());
        }
    }

    /**
     * Agent configuration passed from workflow definitions.
     * Stored in {@link #agentRegistry} by prefixed name ({@code wf:Name:Version}).
     */
    public record AgentConfig(
            String name,
            String model,
            double temperature,
            int maxTokens,
            double topP,
            String systemPrompt,
            java.util.List<String> tools,
            java.util.List<String> guardrailsInput,
            java.util.List<String> guardrailsOutput,
            java.util.List<String> hooks,
            boolean jsonOutput,
            de.augmentia.oc.engine.core.model.Option<de.augmentia.oc.engine.core.json.Schema> responseSchema,
            java.util.List<de.augmentia.oc.engine.core.eval.VerifyRule> verifyOnStop,
            String dataPolicyRules,
            java.util.List<de.augmentia.oc.engine.core.model.Rule> permissions
    ) {
        public AgentConfig {
            if (name == null) name = "wf:default:1.0.0";
            if (model == null) model = "";
            if (tools == null) tools = java.util.List.of();
            if (guardrailsInput == null) guardrailsInput = java.util.List.of();
            if (guardrailsOutput == null) guardrailsOutput = java.util.List.of();
            if (hooks == null) hooks = java.util.List.of();
            if (responseSchema == null) responseSchema = de.augmentia.oc.engine.core.model.Option.none();
            if (verifyOnStop == null) verifyOnStop = java.util.List.of();
            if (dataPolicyRules == null) dataPolicyRules = "";
            if (permissions == null) permissions = java.util.List.of();
        }
        public AgentConfig(String name, String model, double temperature, int maxTokens, double topP,
                           String systemPrompt, java.util.List<String> tools,
                           java.util.List<String> guardrailsInput, java.util.List<String> guardrailsOutput,
                           java.util.List<String> hooks, boolean jsonOutput,
                           de.augmentia.oc.engine.core.model.Option<de.augmentia.oc.engine.core.json.Schema> responseSchema) {
            this(name, model, temperature, maxTokens, topP, systemPrompt, tools, guardrailsInput,
                    guardrailsOutput, hooks, jsonOutput, responseSchema, java.util.List.of(), "", java.util.List.of());
        }
    }

    /**
     * Looks up or stores an agent config by name.
     * A supplied config replaces the previous entry, so UI/reload changes take
     * effect for the next turn. A missing config keeps the stored entry or
     * creates a neutral default.
     */
    public AgentConfig resolveAgentConfig(String name, AgentConfig config) {
        if (config != null) {
            agentRegistry.put(name, config);
            return config;
        }
        AgentConfig existing = agentRegistry.get(name);
        if (existing != null) return existing;
        AgentConfig defaultConfig = new AgentConfig(name, null, 0.3, 4096, 1.0, null,
                java.util.List.of(), java.util.List.of(), java.util.List.of(), java.util.List.of(), false,
                de.augmentia.oc.engine.core.model.Option.none());
        agentRegistry.put(name, defaultConfig);
        return defaultConfig;
    }

    /**
     * Runs a prompt with an explicit agent config.
     * The config is stored in the registry by name (if not already present).
     */
    public de.augmentia.oc.engine.core.model.EngineResult runPrompt(String agentName, String prompt, AgentConfig config) {
        return runPrompt(null, agentName, prompt, config, true, null, null, de.augmentia.oc.engine.core.model.Principal.anonymous());

    }

    /**
     * Runs a prompt, optionally on an existing session.
     * If existingSession is null, a new session is created.
     * Quarkus Engine delegates to this method for the core loop.
     */
    public de.augmentia.oc.engine.core.model.EngineResult runPrompt(
            de.augmentia.oc.engine.core.model.SessionId existingSession,
            String agentName, String prompt, AgentConfig config,
            boolean storePrompt,
            de.augmentia.oc.engine.runtime.workflow.WorkflowStepProvider workflowStepProvider,
            de.augmentia.oc.engine.runtime.workflow.WorkflowStepContext workflowContext,
            de.augmentia.oc.engine.core.model.Principal principal) {
        return runPrompt(existingSession, agentName, prompt, config, storePrompt,
                workflowStepProvider, workflowContext, principal, null);
    }

    /**
     * Same as above, but lets the outer engine supply its prepared agent
     * profile, model info, step, tool snapshot and context builder.
     */
    public de.augmentia.oc.engine.core.model.EngineResult runPrompt(
            de.augmentia.oc.engine.core.model.SessionId existingSession,
            String agentName, String prompt, AgentConfig config,
            boolean storePrompt,
            de.augmentia.oc.engine.runtime.workflow.WorkflowStepProvider workflowStepProvider,
            de.augmentia.oc.engine.runtime.workflow.WorkflowStepContext workflowContext,
            de.augmentia.oc.engine.core.model.Principal principal,
            ExecutionOverrides overrides) {
        return runPrompt(existingSession, agentName, prompt, config, storePrompt,
                workflowStepProvider, workflowContext, principal, overrides, false);
    }

    /**
     * Variant for callers that already hold a durable claim. The caller is
     * responsible for releasing it; this prevents a resume from dropping a
     * claim and racing another instance between release and re-acquire.
     */
    public de.augmentia.oc.engine.core.model.EngineResult runPrompt(
            de.augmentia.oc.engine.core.model.SessionId existingSession,
            String agentName, String prompt, AgentConfig config,
            boolean storePrompt,
            de.augmentia.oc.engine.runtime.workflow.WorkflowStepProvider workflowStepProvider,
            de.augmentia.oc.engine.runtime.workflow.WorkflowStepContext workflowContext,
            de.augmentia.oc.engine.core.model.Principal principal,
            ExecutionOverrides overrides, boolean claimPreAcquired) {
        String name = (agentName == null || agentName.isBlank()) ? "build" : agentName;
        if (principal == null) principal = de.augmentia.oc.engine.core.model.Principal.anonymous();
        AgentConfig resolved = resolveAgentConfig(name, config);

        de.augmentia.oc.engine.core.model.Option<de.augmentia.oc.engine.core.json.Schema> responseSchema =
                resolved.responseSchema() == null
                        ? de.augmentia.oc.engine.core.model.Option.none()
                        : resolved.responseSchema();
        de.augmentia.oc.engine.core.model.Option<de.augmentia.oc.engine.core.json.JsonValue> structured =
                de.augmentia.oc.engine.core.model.Option.none();

        String normalizedPrompt = prompt == null ? "" : prompt;
        de.augmentia.oc.engine.core.model.SessionId session;
        if (existingSession != null) {
            session = existingSession;
        } else {
            session = createSession(name, "temporal", "workspace");
        }

        // Claim-based execution guard: at most one active execution per session.
        // A leftover claim after a crash is recovered by QocEngine.recover().
        ClaimLease claimLease = null;
        if (!claimPreAcquired) {
            de.augmentia.oc.engine.core.model.Option<de.augmentia.oc.engine.core.model.Claim> claim =
                    stores.claims().acquire(session, clock.now());
            if (claim.isEmpty()) {
                return de.augmentia.oc.engine.core.model.EngineResult.failed(
                        "session is already being executed: " + session.value(), false);
            }
            claimLease = new ClaimLease(stores.claims(), claim.orElseThrow(), clock,
                    Thread.currentThread(), () -> {});
        }
        directExecutions.add(session);
        try {
        if ((workflowStepProvider == null) != (workflowContext == null)) {
            return de.augmentia.oc.engine.core.model.EngineResult.failed(
                    "workflowStepProvider and workflowContext must be provided together", false);
        }
        LoopMode loopMode = (workflowStepProvider != null && workflowContext != null)
                ? LoopMode.WORKFLOW : LoopMode.AGENT;
        boolean workflowMode = loopMode == LoopMode.WORKFLOW;
        boolean overridesPreflight = overrides != null && overrides.step() != null;
        // Preflight checks (skip in workflow mode and when the outer engine
        // already ran them with its full provider context)
        if (!workflowMode && !overridesPreflight && engineConfig.preflightEnabled() && preflightChecker != null) {
            var preflightCtx = preflightContext != null ? preflightContext
                    : new de.augmentia.oc.engine.runtime.resilience.PreflightChecker.PreflightContext(
                            null, null, () -> true, java.nio.file.Path.of("."));
            var preflightResult = preflightChecker.check(preflightCtx);
            if (!preflightResult.passed()) {
                metrics.count("qoc_preflight_failures");
                StringBuilder msg = new StringBuilder("Pre-flight checks failed:\n");
                for (var issue : preflightResult.issues()) {
                    msg.append("  - ").append(issue.type()).append(": ").append(issue.message()).append("\n");
                }
                if (engineConfig.webhookEnabled() && webhookAlerter != null) {
                    webhookAlerter.alert(new de.augmentia.oc.engine.runtime.resilience.WebhookAlerter.Alert(
                            session.value(), "preflight", msg.toString(), null,
                            java.util.List.of(), java.time.Instant.now()));
                }
                return de.augmentia.oc.engine.core.model.EngineResult.failed(msg.toString(), false);
            }
        }

        // Store the prompt in the conversation (skip if already stored by caller)
        if (storePrompt) {
            turnPersistence.appendUser(session, normalizedPrompt);
        }

        // If no provider/step is wired AND not in workflow mode, return placeholder
        if (!workflowMode && (provider == null || step == null)) {
            return de.augmentia.oc.engine.core.model.EngineResult.completed(
                    "Session " + session.value() + " created. Prompt queued (no provider wired): " + normalizedPrompt,
                    "COMPLETED", 0, 0);
        }
        // Schema-aware step/snapshot (structured output via submit_result tool).
        de.augmentia.oc.engine.runtime.step.Step runStep =
                overrides != null && overrides.step() != null ? overrides.step() : step;
        de.augmentia.oc.engine.core.contract.tool.ToolSnapshot runSnapshot =
                overrides != null && overrides.toolSnapshot() != null
                        ? overrides.toolSnapshot() : toolSnapshot;
        de.augmentia.oc.engine.runtime.context.ContextBuilder activeContextBuilder =
                overrides != null && overrides.contextBuilder() != null
                        ? overrides.contextBuilder() : contextBuilder;
        if ((overrides == null || overrides.step() == null)
                && !workflowMode && responseSchema.isPresent() && provider != null) {
            de.augmentia.oc.engine.core.contract.tool.ToolSnapshot base = runSnapshot == null
                    ? (toolSnapshot == null
                            ? new de.augmentia.oc.engine.core.contract.tool.ToolSnapshot(java.util.Map.of())
                            : toolSnapshot)
                    : runSnapshot;
            de.augmentia.oc.engine.core.contract.tool.ToolSnapshot withSchema =
                    de.augmentia.oc.engine.runtime.tool.structured.SubmitResult.withTool(base, responseSchema.orElseThrow());
            de.augmentia.oc.engine.core.contract.tool.Hooks noopHooks = new de.augmentia.oc.engine.core.contract.tool.Hooks() {
                public de.augmentia.oc.engine.core.contract.tool.ToolCall beforeToolCall(
                        de.augmentia.oc.engine.core.contract.tool.ToolContext context,
                        de.augmentia.oc.engine.core.contract.tool.ToolCall call) { return call; }
                public de.augmentia.oc.engine.core.contract.tool.ToolResult afterToolCall(
                        de.augmentia.oc.engine.core.contract.tool.ToolContext context,
                        de.augmentia.oc.engine.core.contract.tool.ToolResult result) { return result; }
            };
            de.augmentia.oc.engine.runtime.tool.runtime.ToolRuntime schemaRuntime =
                    new de.augmentia.oc.engine.runtime.tool.runtime.ToolRuntime(
                            withSchema, de.augmentia.oc.engine.runtime.tool.runtime.ToolAuthorizer.defaultAuthorizer(),
                            request -> { /* no-op permission gate: submit_result allowed */ },
                            noopHooks, stores.toolOutputs(), stores.toolCache(),
                            (int) Math.max(1, engineConfig.stepTimeoutSeconds()));
            runStep = new de.augmentia.oc.engine.runtime.step.Step(provider, schemaRuntime);
            runSnapshot = withSchema;
        }

        // Full LLM execution with resolved agent config
        try {
            stores.journal().append(new de.augmentia.oc.engine.core.model.EventDraft(
                    session.value(), 1,
                    new de.augmentia.oc.engine.core.model.SessionEvent.ExecutionStarted(session)));
            SessionInfo info = stores.sessions().info(session).orElseThrow();
            AgentId agentId;
            try {
                agentId = AgentId.parse(name);
            } catch (IllegalArgumentException e) {
                agentId = AgentId.create();
            }
            de.augmentia.oc.engine.runtime.context.AgentProfile agent =
                    overrides != null && overrides.agentProfile() != null
                            ? overrides.agentProfile()
                            : new de.augmentia.oc.engine.runtime.context.AgentProfile(
                                    agentId,
                                    Option.some(buildSystemPromptWithVerify(resolved)),
                                    // Factory agents need room to inspect the
                                    // task, write code/tests and run Maven. The
                                    // former fixed limit of 10 steps was consumed
                                    // by reconnaissance alone; 40 still hit the
                                    // interactive soft boundary on larger specs.
                                    200, resolved.permissions() == null ? java.util.List.of() : resolved.permissions(), false, null,
                                    resolved.verifyOnStop() == null ? java.util.List.of() : resolved.verifyOnStop(),
                                    Option.some(resolved.temperature()), Option.some(resolved.topP()));

            de.augmentia.oc.engine.core.contract.provider.ModelInfo model =
                    overrides != null && overrides.modelInfo() != null
                            ? overrides.modelInfo()
                            : buildModelInfo(resolved);

            // Effective rules for tools that make per-agent decisions. This is
            // the same composition ContextBuilder uses for its tool/skill
            // filtering, but the rules travel with the tool call so tools do
            // not need to resolve a global agent registry.
            java.util.List<de.augmentia.oc.engine.core.model.Rule> effectivePermissions =
                    new java.util.ArrayList<>();
            effectivePermissions.addAll(activeContextBuilder.defaultPermissions());
            if (agent.permissions() != null) effectivePermissions.addAll(agent.permissions());
            if (info.permissions() != null) effectivePermissions.addAll(info.permissions());
            effectivePermissions = java.util.List.copyOf(effectivePermissions);

            int stepNo = 1;
            StringBuilder sb = new StringBuilder();
            // Step budget:
            //   workflowMode         → workflowMaxSteps (node loop, not agent loop)
            //   agent.maxSteps() > 0 → that limit, with a status notice and a
            //                          "continue?" question at the boundary
            //   otherwise (0)        → unlimited
            int maxSteps = workflowMode ? workflowMaxSteps
                    : (agent.maxSteps() > 0 ? agent.maxSteps() : 0);
            // Interactive sessions (ask mode INTERACTIVE, non-subagent) get a
            // soft boundary with a status message and a yes/no continue question.
            boolean interactiveTurn = !workflowMode
                    && agent.askMode() == de.augmentia.oc.engine.core.contract.permission.AskMode.INTERACTIVE
                    && !"subagent".equalsIgnoreCase(name);
            int softStepLimit = interactiveTurn ? Math.max(1, maxSteps > 0 ? maxSteps : 100) : 0;
            boolean continueApproved = false;
            int retryAttempts = 0;
            int maxRetries = 2;
            boolean leakRetried = false;
            boolean leakRepairPending = false;
            final String LEAK_REPAIR_HINT =
                    "The previous attempt returned provider-native tool-call markup instead of a final answer. "
                            + "Do not emit DSML or other provider-native tool-call markup; use proper tool calls or plain text.";
            int totalToolCalls = 0;
            long totalInputTokens = 0;
long totalOutputTokens = 0;
            // Measured prompt size (provider-reported input tokens) of the previous
            // call; drives proactive compaction before the next LLM call.
            long lastMeasuredTokens = 0;
            boolean workflowDone = false;
            java.time.Instant turnStarted = clock.now();
            java.util.List<de.augmentia.oc.engine.core.contract.tool.ToolCall> recentToolCalls = new java.util.ArrayList<>();
            de.augmentia.oc.engine.runtime.resilience.LoopDetector loopDetector = new de.augmentia.oc.engine.runtime.resilience.LoopDetector.Default();
            de.augmentia.oc.engine.core.eval.TurnPolicy turnPolicy = new de.augmentia.oc.engine.core.eval.TurnPolicy(
                    maxSteps > 0 ? maxSteps + 1 : Integer.MAX_VALUE,
                    Math.max(1, engineConfig.maxTurnToolCalls()), Math.max(0, (int) engineConfig.maxTurnTokens()),
                    java.time.Duration.ofMinutes(Math.max(1, engineConfig.maxTurnWallMinutes())));

            /** Streams a plain status line to the live SSE channel (UI-safe). */
            java.util.function.Consumer<String> statusSink = message -> {
                try {
                    eventPublisher.publishLive(session.value(),
                            de.augmentia.oc.engine.core.json.Json.encode(
                                    de.augmentia.oc.engine.core.event.ContractCodec.encode(
                                            new de.augmentia.oc.engine.core.contract.provider.ModelEvent.TextDelta(
                                                    "status", message),
                                            de.augmentia.oc.engine.core.contract.provider.ModelEvent.class)));
                } catch (RuntimeException ignored) {
                    // best-effort status streaming; do not fail the turn
                }
            };

            java.util.function.Consumer<de.augmentia.oc.engine.core.contract.provider.ModelEvent> liveSink =
                    event -> {
                        try {
                            eventPublisher.publishLive(session.value(),
                                    de.augmentia.oc.engine.core.json.Json.encode(
                                            de.augmentia.oc.engine.core.event.ContractCodec.encode(
                                                    event, de.augmentia.oc.engine.core.contract.provider.ModelEvent.class)));
                        } catch (RuntimeException ignored) {
                            // best-effort live streaming; do not fail the turn
                        }
                    };

            while (maxSteps <= 0 || stepNo <= maxSteps) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new de.augmentia.oc.engine.core.error.Aborted("interrupted");
                }
                // Interactive soft boundary: report progress and ask whether to
                // keep going before running further steps.
                if (interactiveTurn && softStepLimit > 0 && stepNo > softStepLimit && !continueApproved) {
                    statusSink.accept("\n\n---\n\n**[Status] Step " + (stepNo - 1) + " von "
                            + softStepLimit + " reached.** Continuation required.");
                    boolean proceed = askContinue(session, stepNo);
                    if (!proceed) break;
                    continueApproved = true; // one approval extends the whole turn
                    softStepLimit += Math.max(softStepLimit, 100);
                }

                de.augmentia.oc.engine.core.model.MessageId stepMessageId =
                        de.augmentia.oc.engine.core.model.MessageId.create();
                java.time.Instant stepStartedAt = clock.now();
                de.augmentia.oc.engine.runtime.step.StepResult result;
                if (workflowMode) {
                    java.util.logging.Logger.getLogger(QocEngine.class.getName()).fine("Workflow mode: step=" + stepNo);
                    result = workflowStepProvider.provideStep(stepNo, workflowContext);
                } else {
                    de.augmentia.oc.engine.runtime.skill.SkillSelection selection =
                            overrides == null ? null : overrides.skillSelection();
                    de.augmentia.oc.engine.runtime.context.Prepared prepared = prepareTurn(
                            activeContextBuilder, info, agent, model, runSnapshot, stepNo,
                            de.augmentia.oc.engine.core.model.Option.none(), selection, overrides);

                    if (leakRepairPending) {
                        prepared = prepared.withSystem(LEAK_REPAIR_HINT);
                        leakRepairPending = false;
                    }

                    // Proactive compaction: the provider-reported prompt size of the
                    // previous call exceeded the configured fraction of the context
                    // window. No token estimation — measured tokens only.
                    int contextWindow = model.limits() == null ? 0 : model.limits().context();
                    double compactionThreshold = engineConfig.compactionThreshold();
                    if ((overrides == null || overrides.compactionEnabled())
                            && compactionService != null
                            && proactiveCompactionDue(lastMeasuredTokens, compactionThreshold, contextWindow)) {
                        try {
                            var compactionResult = compactionService.compact(session,
                                    de.augmentia.oc.engine.core.model.CompactionReason.OVERFLOW,
                                    new de.augmentia.oc.engine.core.model.ModelRef(model.providerId(), model.id()),
                                    contextWindow,
                                    de.augmentia.oc.engine.core.model.Option.none(),
                                    de.augmentia.oc.engine.core.model.Seq.of(stores.journal().lastSeq(session.value()).value()),
                                    clock.now());
                            logCompactionResult(compactionResult, session);
                        } catch (RuntimeException e) {
                            // Compaction failed — send the (possibly too large) context
                            // anyway; the reactive overflow path can still recover.
                            LOG.warning("proactive compaction failed for " + session.value()
                                    + ": " + e.getMessage());
                        }
                        prepared = prepareTurn(activeContextBuilder, info, agent, model, runSnapshot,
                                stepNo, de.augmentia.oc.engine.core.model.Option.none(), selection, overrides);
                        lastMeasuredTokens = 0;
                    }

                    de.augmentia.oc.engine.core.contract.tool.ToolContext toolContext =
                            new de.augmentia.oc.engine.core.contract.tool.ToolContext(
                                    session, info.agent(),
                                    stepMessageId,
                                    de.augmentia.oc.engine.core.model.CallId.create(),
                                    null, principal, toolTokenService, effectivePermissions, memoryScope(info));

                    result = runStep.run(prepared, toolContext, liveSink);
                }

                if (!workflowMode
                        && (overrides == null || overrides.compactionEnabled())
                        && result instanceof de.augmentia.oc.engine.runtime.step.StepResult.NeedsCompaction) {
                    // Compact and retry
                    if (compactionService != null) try {
                        var compactionResult = compactionService.compact(session,
                                de.augmentia.oc.engine.core.model.CompactionReason.OVERFLOW,
                                new de.augmentia.oc.engine.core.model.ModelRef(model.providerId(), model.id()),
                                de.augmentia.oc.engine.core.model.Option.none(),
                                de.augmentia.oc.engine.core.model.Seq.of(stores.journal().lastSeq(session.value()).value()),
                                clock.now());
                        logCompactionResult(compactionResult, session);
                    } catch (RuntimeException e) {
                        LOG.warning("reactive compaction failed for " + session.value()
                                + ": " + e.getMessage());
                    }
                    de.augmentia.oc.engine.runtime.skill.SkillSelection selection =
                            overrides == null ? null : overrides.skillSelection();
                    de.augmentia.oc.engine.runtime.context.Prepared prepared = prepareTurn(
                            activeContextBuilder, info, agent, model, runSnapshot, stepNo,
                            de.augmentia.oc.engine.core.model.Option.none(), selection, overrides);
                    // Reactive compaction rebuilt the context; measure again next call.
                    lastMeasuredTokens = 0;
                    de.augmentia.oc.engine.core.contract.tool.ToolContext toolContext =
                            new de.augmentia.oc.engine.core.contract.tool.ToolContext(
                                    session, info.agent(),
                                    stepMessageId,
                                    de.augmentia.oc.engine.core.model.CallId.create(),
                                    null, principal, toolTokenService, effectivePermissions, memoryScope(info));
                    result = runStep.run(prepared, toolContext, liveSink);
                }

                if (result instanceof de.augmentia.oc.engine.runtime.step.StepResult.WorkflowDone) {
                    workflowDone = true;
                    break;
                }
                if (workflowMode && result instanceof de.augmentia.oc.engine.runtime.step.StepResult.NeedsCompaction) {
                    return de.augmentia.oc.engine.core.model.EngineResult.failed(
                            "Workflow step requested compaction; insert a compact node before the context agent",
                            false);
                }

                if (result instanceof de.augmentia.oc.engine.runtime.step.StepResult.Paused paused) {
                    // Suspend session and return paused result
                    return de.augmentia.oc.engine.core.model.EngineResult.paused(paused.approvalId(), paused.approvalUrl(),
                            "Session " + session.value() + " — paused");
                }

                if (result instanceof de.augmentia.oc.engine.runtime.step.StepResult.Failed failed) {
                    boolean isLeak = failed.kind() instanceof de.augmentia.oc.engine.core.contract.provider.FailureKind.InvalidOutput io
                            && io.classification() == de.augmentia.oc.engine.core.contract.provider.InvalidOutputClassification.TOOL_CALL_LEAK;
                    if (isLeak) {
                        if (!leakRetried) {
                            leakRetried = true;
                            leakRepairPending = true;
                            java.util.logging.Logger.getLogger(QocEngine.class.getName())
                                    .warning("Session " + session.value() + " step " + stepNo
                                            + ": tool-call markup detected; retrying once with repair hint");
                            statusSink.accept("[Retry] Tool-call markup detected in LLM response; retrying with repair hint");
                            stepNo++;
                            continue;
                        }
                        return de.augmentia.oc.engine.core.model.EngineResult.failed(
                                "Session " + session.value() + " — LLM failed: " + failed.message(), false);
                    }
                    int maxAttempts = Math.max(1, engineConfig.retryMaxAttempts());
                    if (retryAttempts < maxAttempts) {
                        // Phase 1: Error classification
                        de.augmentia.oc.engine.runtime.resilience.ErrorClassifier.ErrorType errorType =
                                classifyFailureKind(failed.kind());

                        // Honor retryAfter from RateLimited/ProviderInternal when present.
                        java.time.Duration retryAfter = null;
                        if (failed.kind() instanceof de.augmentia.oc.engine.core.contract.provider.FailureKind.RateLimited rl) {
                            retryAfter = rl.retryAfter().orElse(null);
                        } else if (failed.kind() instanceof de.augmentia.oc.engine.core.contract.provider.FailureKind.ProviderInternal pi) {
                            retryAfter = pi.retryAfter().orElse(null);
                        }

                        if (errorType == de.augmentia.oc.engine.runtime.resilience.ErrorClassifier.ErrorType.PERMANENT) {
                            if (engineConfig.webhookEnabled() && webhookAlerter != null) {
                                webhookAlerter.alert(new de.augmentia.oc.engine.runtime.resilience.WebhookAlerter.Alert(
                                        session.value(), "permanent", failed.message(), null,
                                        java.util.List.of(), java.time.Instant.now()));
                            }
                            return de.augmentia.oc.engine.core.model.EngineResult.failed(
                                    "Session " + session.value() + " — LLM failed: " + failed.message(), false);
                        }

                        // Phase 2: Triage for correctable errors
                        if (errorType == de.augmentia.oc.engine.runtime.resilience.ErrorClassifier.ErrorType.CORRECTABLE
                                && engineConfig.triageEnabled() && triageService != null) {
                            metrics.count("qoc_triage_attempts");
                            var triageCtx = new de.augmentia.oc.engine.runtime.resilience.TriageService.TriageContext(
                                    null, failed.message(), null, null, retryAttempts, engineConfig.triageMaxAttempts());
                            var triageResult = triageService.analyze(triageCtx);
                            if (!triageResult.retryable()) {
                                metrics.count("qoc_triage_non_retryable");
                                return de.augmentia.oc.engine.core.model.EngineResult.failed(
                                        "Session " + session.value() + " — LLM failed: " + failed.message(), false);
                            }
                        }

                        // Delay (honor retryAfter from FailureKind when present)
                        long delaySeconds;
                        if (retryAfter != null) {
                            delaySeconds = Math.max(0, retryAfter.toSeconds());
                        } else if (retryPolicy != null) {
                            java.time.Duration d = retryPolicy.delay(retryAttempts, errorType);
                            delaySeconds = d.toSeconds();
                        } else if (retryAttempts == 0) {
                            delaySeconds = Math.max(0, engineConfig.retryDelay1Seconds());
                        } else if (retryAttempts == 1) {
                            delaySeconds = Math.max(0, engineConfig.retryDelay2Seconds());
                        } else {
                            delaySeconds = 0;
                        }
                        if (delaySeconds > 0) {
                            try { Thread.sleep(delaySeconds * 1000L); } catch (InterruptedException ie) {
                                Thread.currentThread().interrupt();
                                return de.augmentia.oc.engine.core.model.EngineResult.cancelled();
                            }
                        }
                        retryAttempts++;
                        stepNo++;
                        continue;
                    }
                    return de.augmentia.oc.engine.core.model.EngineResult.failed(
                            "Session " + session.value() + " — LLM failed: " + failed.message(), true);
                }

                if (result instanceof de.augmentia.oc.engine.runtime.step.StepResult.Finished finished) {
                    // Text deltas and tool calls are already streamed to the UI
                    // exactly once via the live sink passed to Step.run; do not
                    // re-publish finished.events() here (that duplicated them).
                    boolean hasToolCalls = finished.toolCalls() != null && !finished.toolCalls().isEmpty();
                    for (de.augmentia.oc.engine.core.contract.provider.ModelEvent event : finished.events()) {
                        if (event instanceof de.augmentia.oc.engine.core.contract.provider.ModelEvent.TextDelta d) {
                            sb.append(d.text());
                        } else if (event instanceof de.augmentia.oc.engine.core.contract.provider.ModelEvent.TextEnded e) {
                            if (sb.length() == 0) sb.append(e.text());
                        }
                    }

                    // Publish tool results via EventPublisher
                    for (de.augmentia.oc.engine.runtime.step.StepResult.ToolCallOutcome outcome : finished.toolCalls()) {
                        de.augmentia.oc.engine.core.contract.tool.ToolCall call = outcome.call();
                        String resultText;
                        if (outcome.outcome() instanceof de.augmentia.oc.engine.core.contract.tool.ToolOutcome.Ok ok) {
                            StringBuilder tr = new StringBuilder();
                            for (de.augmentia.oc.engine.core.model.ToolContent tc : ok.result().content()) {
                                if (tc instanceof de.augmentia.oc.engine.core.model.ToolContent.TextItem ti) {
                                    if (tr.length() > 0) tr.append('\n');
                                    tr.append(ti.text());
                                }
                            }
                            resultText = tr.toString();
                        } else if (outcome.outcome() instanceof de.augmentia.oc.engine.core.contract.tool.ToolOutcome.Failed failed) {
                            resultText = "Error: " + (failed.error() == null ? "unknown" : failed.error());
                        } else {
                            resultText = "(kein Ergebnis)";
                        }
                        if (resultText.length() > 800) {
                            resultText = resultText.substring(0, 800) + "…";
                        }
                        eventPublisher.publishToolResult(session.value(), call.id().value(), resultText);
                    }

                    // Extract structured result from submit_result tool call (if any).
                    for (de.augmentia.oc.engine.runtime.step.StepResult.ToolCallOutcome sco : finished.toolCalls()) {
                        if (sco.call().name().value().equals("submit_result")
                                && sco.outcome() instanceof de.augmentia.oc.engine.core.contract.tool.ToolOutcome.Ok ok) {
                            structured = de.augmentia.oc.engine.core.model.Option.some(sco.call().input());
                        }
                    }

                    // Persist only this step's text and tool cards. The journal
                    // gets the same message ID so a projection rebuild can
                    // reconstruct exactly this assistant message.
                    de.augmentia.oc.engine.core.model.ModelRef responseModel = info.model()
                            .orElse(new de.augmentia.oc.engine.core.model.ModelRef(
                                    model.providerId(), model.id()));
                    String stepText = de.augmentia.oc.engine.runtime.execution.TurnPersistence
                            .textOf(finished.events());
                    appendStepEvents(session, stepMessageId, info.agent(), responseModel,
                            stepText, finished.toolCalls(), finished.reason(),
                            finished.usage(), stepStartedAt);
                    turnPersistence.appendAssistant(session, stepMessageId, info.agent(), responseModel,
                            stepText, finished.toolCalls(), finished.reason(), finished.usage());

                    // Structured output is terminal: the reserved tool carries
                    // the final result and must not be treated as a loop.
                    boolean submitted = false;
                    for (de.augmentia.oc.engine.runtime.step.StepResult.ToolCallOutcome outcome : finished.toolCalls()) {
                        if (de.augmentia.oc.engine.runtime.tool.structured.SubmitResult.TOOL_NAME
                                .equals(outcome.call().name().value())) {
                            if (outcome.outcome() instanceof de.augmentia.oc.engine.core.contract.tool.ToolOutcome.Ok ok) {
                                structured = ok.result().output();
                                submitted = true;
                            } else if (outcome.outcome() instanceof de.augmentia.oc.engine.core.contract.tool.ToolOutcome.Failed failed) {
                                return de.augmentia.oc.engine.core.model.EngineResult.failed(
                                        "Session " + session.value() + " — submit_result failed: "
                                                + failed.error(), false);
                            }
                        }
                    }
                    if (submitted) break;

                    // Loop detection
                    for (de.augmentia.oc.engine.runtime.step.StepResult.ToolCallOutcome outcome : finished.toolCalls()) {
                        recentToolCalls.add(outcome.call());
                        if (recentToolCalls.size() > 20) recentToolCalls.remove(0);
                    }
                    if (!finished.toolCalls().isEmpty()) {
                        for (de.augmentia.oc.engine.runtime.step.StepResult.ToolCallOutcome outcome : finished.toolCalls()) {
                            if (loopDetector.isLoop(recentToolCalls, outcome.call(), engineConfig.loopDetectionThreshold())) {
                                metrics.count("qoc_loop_detections");
                                return de.augmentia.oc.engine.core.model.EngineResult.failed(
                                        "Session " + session.value() + " — Loop detected: " + outcome.call().name().value(), false);
                            }
                        }
                    }

                    // Turn policy. ANSWER_NOW means "force a final answer
                    // now" (TurnPolicy reserves headroom for it); the turn
                    // must not end silently with only tool calls.
                    totalToolCalls += finished.toolCalls().size();
                    totalInputTokens += finished.usage().input();
                    totalOutputTokens += finished.usage().output();
                    // Provider-reported prompt size of this call; the next iteration
                    // uses it to decide whether proactive compaction is due.
                    lastMeasuredTokens = finished.usage().input() > 0
                            ? finished.usage().input()
                            : finished.usage().total();
                    if (workflowMode) {
                        // Workflow mode never runs TurnPolicy or a forced final LLM step.
                        stepNo++;
                        continue;
                    } else {
                        if (!hasToolCalls) {
                            // Verify-on-Stop Guards: check required conditions before finishing.
                            if (!agent.verifyOnStop().isEmpty()) {
                                List<de.augmentia.oc.engine.core.eval.VerifyRule> failedRules = new java.util.ArrayList<>();
                                for (de.augmentia.oc.engine.core.eval.VerifyRule rule : agent.verifyOnStop()) {
                                    boolean ok = evaluateVerifyCondition(rule.condition(), recentToolCalls);
                                    if (!ok) failedRules.add(rule);
                                }
                                if (!failedRules.isEmpty()) {
                                    metrics.count("qoc_verify_failures");
                                    String missing = failedRules.stream()
                                            .map(r -> r.condition().toString())
                                            .collect(java.util.stream.Collectors.joining(", "));
                                    String msg = "\n\n**[Verify-on-Stop] Unvollstaendig:** Erforderliche Schritte nicht ausgefuehrt: "
                                            + missing + ". Bitte fuehre die fehlenden Schritte aus.";
                                    statusSink.accept(msg);
                                    turnPersistence.appendSynthetic(session, msg, "verify-on-stop");
                                    boolean shouldContinue = failedRules.stream()
                                            .anyMatch(r -> r.onFail() == de.augmentia.oc.engine.core.eval.VerifyAction.CONTINUE);
                                    boolean shouldFail = failedRules.stream()
                                            .anyMatch(r -> r.onFail() == de.augmentia.oc.engine.core.eval.VerifyAction.FAIL);
                                    if (shouldFail) {
                                        return de.augmentia.oc.engine.core.model.EngineResult.failed(
                                                "Session " + session.value() + " — Verify-on-Stop failed: " + missing, false);
                                    }
                                    if (shouldContinue) {
                                        stepNo++;
                                        continue;
                                    }
                                    // WARN: fall through to break (mark as incomplete but finish)
                                }
                            }
                            break;
                        }
                    }
                    de.augmentia.oc.engine.core.eval.TurnPolicy.Decision decision =
                            turnPolicy.decide(stepNo, totalToolCalls,
                                    de.augmentia.oc.engine.core.model.TokenCount.of(totalInputTokens, totalOutputTokens),
                                    java.time.Duration.between(turnStarted, clock.now()));
                    if (decision == de.augmentia.oc.engine.core.eval.TurnPolicy.Decision.CONTINUE) {
                        stepNo++;
                        continue;
                    }
                    // Interactive sessions: the step boundary is soft — report
                    // status and ask whether to keep going instead of ending
                    // the turn abruptly.
                    if (interactiveTurn && softStepLimit > 0 && !continueApproved
                            && stepNo >= softStepLimit
                            && decision == de.augmentia.oc.engine.core.eval.TurnPolicy.Decision.ANSWER_NOW) {
                        statusSink.accept("\n\n---\n\n**[Status] Step " + (stepNo - 1) + " von "
                                + softStepLimit + " reached.** Continuation required.");
                        if (askContinue(session, stepNo)) {
                            continueApproved = true;
                            softStepLimit += Math.max(softStepLimit, 100);
                            continue;
                        }
                    }
                    // ANSWER_NOW or FAIL_TURN: run one forced final step with
                    // tools disabled so the model produces a closing text
                    // answer instead of the turn ending without a reply.
                    de.augmentia.oc.engine.runtime.skill.SkillSelection selection =
                            overrides == null ? null : overrides.skillSelection();
                    de.augmentia.oc.engine.runtime.context.Prepared finalPrepared = prepareTurn(
                            activeContextBuilder, info, agent, model, runSnapshot, stepNo,
                            de.augmentia.oc.engine.core.model.Option.some(
                                    new de.augmentia.oc.engine.core.contract.provider.Choice.None()),
                            selection, overrides);
                    de.augmentia.oc.engine.core.model.MessageId finalMessageId =
                            de.augmentia.oc.engine.core.model.MessageId.create();
                    java.time.Instant finalStartedAt = clock.now();
                    de.augmentia.oc.engine.core.contract.tool.ToolContext finalToolContext =
                            new de.augmentia.oc.engine.core.contract.tool.ToolContext(
                                    session, info.agent(),
                                    finalMessageId,
                                    de.augmentia.oc.engine.core.model.CallId.create(),
                                    null, principal, toolTokenService, effectivePermissions, memoryScope(info));
                    de.augmentia.oc.engine.runtime.step.StepResult finalResult =
                            runStep.run(finalPrepared, finalToolContext, liveSink);
                    if (finalResult instanceof de.augmentia.oc.engine.runtime.step.StepResult.Finished finalFinished) {
                        String finalText = de.augmentia.oc.engine.runtime.execution.TurnPersistence
                                .textOf(finalFinished.events());
                        if (!finalText.isEmpty()) sb.append(finalText);
                        // Persist only the final step's text; blocked tool calls
                        // are still stored in the ToolCards for history consistency.
                        de.augmentia.oc.engine.core.model.ModelRef finalResponseModel = info.model()
                                .orElse(new de.augmentia.oc.engine.core.model.ModelRef(
                                        model.providerId(), model.id()));
                        appendStepEvents(session, finalMessageId, info.agent(), finalResponseModel,
                                finalText, finalFinished.toolCalls(), finalFinished.reason(),
                                finalFinished.usage(), finalStartedAt);
                        turnPersistence.appendAssistant(session, finalMessageId, info.agent(),
                                finalResponseModel, finalText, finalFinished.toolCalls(),
                                finalFinished.reason(), finalFinished.usage());
                    }
                    break;
                }
            }

            if (workflowMode && !workflowDone) {
                return de.augmentia.oc.engine.core.model.EngineResult.failed(
                        "Workflow exceeded max steps (" + workflowMaxSteps + ") without WorkflowDone", false);
            }

            String answer = sb.toString();
            if (answer.isBlank()) answer = "(no response)";
            // Provenance capture (ext-02, optional, fail-open).
            try {
                de.augmentia.oc.engine.core.port.store.ProvenanceStore ps = extensionPorts.provenance();
                if (ps != null && !(ps instanceof de.augmentia.oc.engine.core.noop.NoOpProvenanceStore)) {
                    java.util.List<String> toolResultIds = new java.util.ArrayList<>();
                    for (de.augmentia.oc.engine.core.contract.tool.ToolCall tc : recentToolCalls) {
                        toolResultIds.add(tc.id().value());
                    }
                    ps.append(session, new de.augmentia.oc.engine.core.model.ProvenanceRecord(
                            de.augmentia.oc.engine.core.model.MessageId.create(),
                            java.util.List.of(),
                            toolResultIds,
                            java.util.List.of(),
                            de.augmentia.oc.engine.core.model.Option.none(),
                            "",
                            clock.now()));
                }
            } catch (RuntimeException ignored) {
            }
            try {
                stores.journal().append(new de.augmentia.oc.engine.core.model.EventDraft(
                        session.value(), 1,
                        new de.augmentia.oc.engine.core.model.SessionEvent.ExecutionSucceeded(session)));
            } catch (RuntimeException ignored) {
            }
            return de.augmentia.oc.engine.core.model.EngineResult.completed(
                    "Session " + session.value() + " — LLM response: " + answer,
                    "COMPLETED", totalInputTokens, totalOutputTokens, structured);
        } catch (de.augmentia.oc.engine.core.error.Aborted e) {
            // Deliberate stop: no model-facing failure and no retry.
            return de.augmentia.oc.engine.core.model.EngineResult.cancelled();
        } catch (RuntimeException e) {
            try {
                stores.journal().append(new de.augmentia.oc.engine.core.model.EventDraft(
                        session.value(), 1,
                        new de.augmentia.oc.engine.core.model.SessionEvent.ExecutionFailed(
                                session, new de.augmentia.oc.engine.core.model.SessionError.Unknown(
                                        "execution", e.getMessage()))));
            } catch (RuntimeException ignored) {
            }
            boolean retryable = !(e instanceof de.augmentia.oc.engine.core.error.Defect)
                    && !(e instanceof IllegalArgumentException)
                    && !(e instanceof IllegalStateException);
            LOG.log(java.util.logging.Level.WARNING,
                    "prompt execution failed for " + session.value() + ": " + e.getMessage(), e);
            return de.augmentia.oc.engine.core.model.EngineResult.failed(
                    "Session " + session.value() + " created. Execution failed: " + e.getMessage(),
                    retryable);
        }
        } finally {
            if (claimLease != null) claimLease.close();
            directExecutions.remove(session);
        }
    }

    public de.augmentia.oc.engine.core.contract.provider.ModelInfo resolveModelInfo(AgentConfig config) {
        return buildModelInfo(config);
    }

    private de.augmentia.oc.engine.core.contract.provider.ModelInfo buildModelInfo(AgentConfig config) {
        if (config == null || config.model() == null || config.model().isBlank()) {
            // The agent inherits the global model, but its own output budget
            // must still apply. Otherwise every factory agent was silently
            // capped at the global default (4096), regardless of its
            // maxTokens setting, and long test/code generations were cut off.
            if (config != null && config.maxTokens() > 0 && modelInfo != null) {
                return new de.augmentia.oc.engine.core.contract.provider.ModelInfo(
                        modelInfo.id(), modelInfo.providerId(), modelInfo.variants(),
                        new de.augmentia.oc.engine.core.contract.provider.ModelInfo.ModelLimits(
                                modelInfo.limits().context(), config.maxTokens()),
                        modelInfo.cost(), modelInfo.capabilities(),
                        modelInfo.compaction(), modelInfo.transport());
            }
            return modelInfo;
        }
        de.augmentia.oc.engine.core.model.ModelId modelId = de.augmentia.oc.engine.core.model.ModelId.create();
        de.augmentia.oc.engine.core.contract.provider.ModelInfo.ModelLimits limits =
                new de.augmentia.oc.engine.core.contract.provider.ModelInfo.ModelLimits(
                        engineConfig.contextWindow(), config.maxTokens() > 0 ? config.maxTokens() : 4096);
        de.augmentia.oc.engine.core.contract.provider.ModelInfo.CostModel cost =
                new de.augmentia.oc.engine.core.contract.provider.ModelInfo.CostModel(
                        de.augmentia.oc.engine.core.model.Money.zero(),
                        de.augmentia.oc.engine.core.model.Money.zero(),
                        de.augmentia.oc.engine.core.model.Money.zero(),
                        de.augmentia.oc.engine.core.model.Money.zero());
        return new de.augmentia.oc.engine.core.contract.provider.ModelInfo(
                modelId,
                de.augmentia.oc.engine.core.model.ProviderId.create(),
                java.util.List.of(),
                limits, cost,
                new de.augmentia.oc.engine.core.contract.provider.ModelInfo.ModelCapabilities(
                        java.util.List.of(), java.util.List.of()),
                de.augmentia.oc.engine.core.model.Option.none(),
                de.augmentia.oc.engine.core.model.Option.none());
    }

    private boolean isOwner(SessionInfo info, String user) {
        if (info == null || user == null || user.isBlank()) return false;
        String owner = info.ownerId();
        if (owner == null || owner.isBlank()) return true;
        if ("anonymous".equalsIgnoreCase(owner) || "opencode".equalsIgnoreCase(owner)
                || "local".equalsIgnoreCase(owner)) return true;
        return owner.equalsIgnoreCase(user);
    }

    /** Replaces the metrics sink after construction (host wiring / tests). */
    public void setMetrics(de.augmentia.oc.engine.core.port.runtime.MetricsPort metrics) {
        if (metrics != null) this.metrics = metrics;
    }

    public java.util.Map<String, Long> resilienceMetrics() {
        java.util.Map<String, Long> values = new java.util.LinkedHashMap<>(metrics.snapshot());
        values.putIfAbsent("preflightFailures", 0L);
        values.putIfAbsent("triageAttempts", 0L);
        values.putIfAbsent("triageNonRetryable", 0L);
        values.putIfAbsent("loopDetections", 0L);
        values.putIfAbsent("verifyFailures", 0L);
        return values;
    }

    private static boolean evaluateVerifyCondition(de.augmentia.oc.engine.core.eval.VerifyCondition condition,
            List<de.augmentia.oc.engine.core.contract.tool.ToolCall> calledTools) {
        return switch (condition) {
            case de.augmentia.oc.engine.core.eval.VerifyCondition.ToolCalled tc ->
                    calledTools.stream().anyMatch(c -> c.name().value().equals(tc.toolName()));
            case de.augmentia.oc.engine.core.eval.VerifyCondition.ToolCalledWith tcw ->
                    calledTools.stream().anyMatch(c -> c.name().value().equals(tcw.toolName()));
            case de.augmentia.oc.engine.core.eval.VerifyCondition.AnyOf ao ->
                    ao.conditions().stream().anyMatch(c -> evaluateVerifyCondition(c, calledTools));
            case de.augmentia.oc.engine.core.eval.VerifyCondition.AllOf ao ->
                    ao.conditions().stream().allMatch(c -> evaluateVerifyCondition(c, calledTools));
        };
    }


    private static String buildSystemPromptWithVerify(de.augmentia.oc.engine.runtime.QocEngine.AgentConfig resolved) {
        String base = resolved.systemPrompt() == null ? "" : resolved.systemPrompt();
        List<de.augmentia.oc.engine.core.eval.VerifyRule> rules = resolved.verifyOnStop();
        if (rules == null || rules.isEmpty()) return base;
        StringBuilder sb = new StringBuilder(base);
        if (!base.isBlank()) sb.append("\n\n");
        sb.append("Abschluss-Bedingungen: Bevor du fertig bist, stelle sicher, dass folgende ");
        sb.append("Tools aufgerufen wurden: ");
        List<String> tools = new java.util.ArrayList<>();
        for (de.augmentia.oc.engine.core.eval.VerifyRule r : rules) {
            if (r.condition() instanceof de.augmentia.oc.engine.core.eval.VerifyCondition.ToolCalled tc) {
                tools.add(tc.toolName());
            } else if (r.condition() instanceof de.augmentia.oc.engine.core.eval.VerifyCondition.ToolCalledWith tcw) {
                tools.add(tcw.toolName());
            }
        }
        sb.append(String.join(", ", tools)).append(".");
        return sb.toString();
    }

    /**
     * Builds a {@link ContextBuilder} for the given workspace, using the host's
     * instruction and skill configuration. Returns {@code null} if no factory
     * was provided (falls back to {@link #contextBuilder()}).
     */
    public de.augmentia.oc.engine.runtime.context.ContextBuilder contextBuilderForWorkspace(java.nio.file.Path workspace) {
        if (workspace == null || contextBuilderForWorkspaceFactory == null) return null;
        try {
            return contextBuilderForWorkspaceFactory.apply(workspace.toAbsolutePath().normalize());
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /** Sets the factory used by {@link #contextBuilderForWorkspace(Path)}. */
    public void setContextBuilderForWorkspaceFactory(
            java.util.function.Function<java.nio.file.Path, de.augmentia.oc.engine.runtime.context.ContextBuilder> factory) {
        this.contextBuilderForWorkspaceFactory = factory;
    }

    /** Sets the factory used by {@link #toolSnapshotForWorkspace(Path)}. */
    public void setToolSnapshotFactory(
            java.util.function.Function<java.nio.file.Path, de.augmentia.oc.engine.core.contract.tool.ToolSnapshot> factory) {
        this.toolSnapshotFactory = factory;
    }

    /** Whether the measured prompt size warrants proactive compaction. */
    static boolean proactiveCompactionDue(long measuredTokens, double threshold, int contextWindow) {
        if (measuredTokens <= 0 || threshold <= 0 || contextWindow <= 0) return false;
        return measuredTokens > (long) (threshold * contextWindow);
    }

    /** Maps a FailureKind to an ErrorClassifier.ErrorType (structural, no message matching). */
    private static de.augmentia.oc.engine.runtime.context.Prepared prepareTurn(
            de.augmentia.oc.engine.runtime.context.ContextBuilder builder,
            SessionInfo info,
            de.augmentia.oc.engine.runtime.context.AgentProfile agent,
            de.augmentia.oc.engine.core.contract.provider.ModelInfo model,
            de.augmentia.oc.engine.core.contract.tool.ToolSnapshot snapshot,
            int stepNo,
            de.augmentia.oc.engine.core.model.Option<de.augmentia.oc.engine.core.contract.provider.Choice> forcedChoice,
            de.augmentia.oc.engine.runtime.skill.SkillSelection selection,
            ExecutionOverrides overrides) {
        de.augmentia.oc.engine.core.model.Option<String> cacheKey =
                overrides == null
                        ? de.augmentia.oc.engine.core.model.Option.none()
                        : overrides.promptCacheKey();
        return builder.prepare(new de.augmentia.oc.engine.runtime.context.ContextBuilder.PrepareRequest(
                info, agent, model, snapshot, de.augmentia.oc.engine.core.model.Seq.zero(), stepNo,
                forcedChoice, de.augmentia.oc.engine.core.model.Option.none(), selection, cacheKey));
    }

    /**
     * Journals the step primitives that the conversation projection rebuild
     * needs: start, final text, tool calls in stream order and the terminal
     * step event. The batch is one journal transaction; the assistant
     * projection is written afterwards under the same MessageId.
     */
    private void appendStepEvents(SessionId session,
                                  de.augmentia.oc.engine.core.model.MessageId messageId,
                                  AgentId agent,
                                  de.augmentia.oc.engine.core.model.ModelRef model,
                                  String text,
                                  List<de.augmentia.oc.engine.runtime.step.StepResult.ToolCallOutcome> toolCalls,
                                  de.augmentia.oc.engine.core.model.FinishReason finish,
                                  de.augmentia.oc.engine.core.model.TokenCount usage,
                                  Instant started) {
        if (session == null || messageId == null || agent == null || model == null) return;
        List<de.augmentia.oc.engine.core.model.EventDraft> drafts = new java.util.ArrayList<>();
        drafts.add(new de.augmentia.oc.engine.core.model.EventDraft(session.value(), 1,
                new de.augmentia.oc.engine.core.model.SessionEvent.StepStarted(
                        session, messageId, agent, model, started)));
        if (text != null && !text.isBlank()) {
            drafts.add(new de.augmentia.oc.engine.core.model.EventDraft(session.value(), 1,
                    new de.augmentia.oc.engine.core.model.SessionEvent.TextEnded(
                            session, messageId, text)));
        }
        if (toolCalls != null) {
            for (de.augmentia.oc.engine.runtime.step.StepResult.ToolCallOutcome outcome : toolCalls) {
                de.augmentia.oc.engine.core.contract.tool.ToolCall call = outcome.call();
                drafts.add(new de.augmentia.oc.engine.core.model.EventDraft(session.value(), 1,
                        new de.augmentia.oc.engine.core.model.SessionEvent.ToolCalled(
                                session, messageId, call.id(), call.name(), call.input(), true)));
                switch (outcome.outcome()) {
                    case de.augmentia.oc.engine.core.contract.tool.ToolOutcome.Ok ok ->
                            drafts.add(new de.augmentia.oc.engine.core.model.EventDraft(session.value(), 1,
                                    new de.augmentia.oc.engine.core.model.SessionEvent.ToolSucceeded(
                                            session, messageId, call.id(), ok.result().content(),
                                            ok.result().metadata(), true)));
                    case de.augmentia.oc.engine.core.contract.tool.ToolOutcome.Failed failed ->
                            drafts.add(new de.augmentia.oc.engine.core.model.EventDraft(session.value(), 1,
                                    new de.augmentia.oc.engine.core.model.SessionEvent.ToolFailed(
                                            session, messageId, call.id(), failed.error(),
                                            failed.metadata(), true)));
                    case de.augmentia.oc.engine.core.contract.tool.ToolOutcome.Empty empty ->
                            drafts.add(new de.augmentia.oc.engine.core.model.EventDraft(session.value(), 1,
                                    new de.augmentia.oc.engine.core.model.SessionEvent.ToolSucceeded(
                                            session, messageId, call.id(),
                                            List.of(new de.augmentia.oc.engine.core.model.ToolContent.TextItem(
                                                    empty.message())),
                                            java.util.Map.of(), true)));
                    case de.augmentia.oc.engine.core.contract.tool.ToolOutcome.InvalidArgument invalid ->
                            drafts.add(new de.augmentia.oc.engine.core.model.EventDraft(session.value(), 1,
                                    new de.augmentia.oc.engine.core.model.SessionEvent.ToolFailed(
                                            session, messageId, call.id(),
                                            new de.augmentia.oc.engine.core.model.SessionError.ToolExecutionError(
                                                    "invalid_argument", invalid.message()),
                                            java.util.Map.of(), true)));
                    case de.augmentia.oc.engine.core.contract.tool.ToolOutcome.Unavailable unavailable ->
                            drafts.add(new de.augmentia.oc.engine.core.model.EventDraft(session.value(), 1,
                                    new de.augmentia.oc.engine.core.model.SessionEvent.ToolFailed(
                                            session, messageId, call.id(),
                                            new de.augmentia.oc.engine.core.model.SessionError.ToolExecutionError(
                                                    "unavailable", unavailable.message()),
                                            java.util.Map.of(), true)));
                    case de.augmentia.oc.engine.core.contract.tool.ToolOutcome.Paused ignored -> {
                        // Paused tool calls are represented by the approval event.
                    }
                }
            }
        }
        drafts.add(new de.augmentia.oc.engine.core.model.EventDraft(session.value(), 1,
                new de.augmentia.oc.engine.core.model.SessionEvent.StepEnded(
                        session, messageId, finish,
                        de.augmentia.oc.engine.core.model.Money.zero(), usage)));
        try {
            stores.journal().appendAll(drafts);
        } catch (RuntimeException e) {
            LOG.warning("cannot journal step for " + session.value() + ": " + e.getMessage());
        }
    }

    private static void logCompactionResult(
            de.augmentia.oc.engine.runtime.compaction.CompactionResult result,
            SessionId session) {
        if (result instanceof de.augmentia.oc.engine.runtime.compaction.CompactionResult.Failed failed) {
            LOG.warning("compaction failed for " + session.value() + ": " + failed.message());
        } else if (result instanceof de.augmentia.oc.engine.runtime.compaction.CompactionResult.PredecessorMissing missing) {
            LOG.warning("compaction predecessor missing for " + session.value() + ": " + missing.message());
        } else if (result instanceof de.augmentia.oc.engine.runtime.compaction.CompactionResult.AlreadyInProgress) {
            LOG.fine("compaction already in progress for " + session.value());
        }
    }

    private static de.augmentia.oc.engine.runtime.resilience.ErrorClassifier.ErrorType classifyFailureKind(
            de.augmentia.oc.engine.core.contract.provider.FailureKind kind) {
        if (kind == null) return de.augmentia.oc.engine.runtime.resilience.ErrorClassifier.ErrorType.TRANSIENT;
        if (kind instanceof de.augmentia.oc.engine.core.contract.provider.FailureKind.InvalidOutput) {
            return de.augmentia.oc.engine.runtime.resilience.ErrorClassifier.ErrorType.CORRECTABLE;
        }
        if (kind instanceof de.augmentia.oc.engine.core.contract.provider.FailureKind.InvalidRequest
                || kind instanceof de.augmentia.oc.engine.core.contract.provider.FailureKind.Authentication
                || kind instanceof de.augmentia.oc.engine.core.contract.provider.FailureKind.QuotaExceeded
                || kind instanceof de.augmentia.oc.engine.core.contract.provider.FailureKind.ContentPolicy
                || kind instanceof de.augmentia.oc.engine.core.contract.provider.FailureKind.UnsupportedOperation
                || kind instanceof de.augmentia.oc.engine.core.contract.provider.FailureKind.NoRoute
                || kind instanceof de.augmentia.oc.engine.core.contract.provider.FailureKind.UnknownProvider) {
            return de.augmentia.oc.engine.runtime.resilience.ErrorClassifier.ErrorType.PERMANENT;
        }
        return de.augmentia.oc.engine.runtime.resilience.ErrorClassifier.ErrorType.TRANSIENT;
    }

}