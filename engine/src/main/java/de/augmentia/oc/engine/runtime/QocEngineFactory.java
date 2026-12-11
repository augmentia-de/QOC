package de.augmentia.oc.engine.runtime;

import de.augmentia.oc.engine.core.contract.permission.PermissionGate;
import de.augmentia.oc.engine.core.contract.provider.ModelInfo;
import de.augmentia.oc.engine.core.contract.provider.ProviderAdapter;
import de.augmentia.oc.engine.core.contract.tool.Hooks;
import de.augmentia.oc.engine.core.contract.tool.ToolCall;
import de.augmentia.oc.engine.core.contract.tool.ToolContext;
import de.augmentia.oc.engine.core.contract.tool.ToolResult;
import de.augmentia.oc.engine.core.contract.tool.ToolSnapshot;
import de.augmentia.oc.engine.core.model.Effect;
import de.augmentia.oc.engine.core.model.ModelId;
import de.augmentia.oc.engine.core.model.ModelRef;
import de.augmentia.oc.engine.core.model.Money;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.ProviderId;
import de.augmentia.oc.engine.core.model.Rule;
import de.augmentia.oc.engine.core.port.runtime.Clock;
import de.augmentia.oc.engine.core.port.runtime.DecisionModel;
import de.augmentia.oc.engine.core.port.world.InstructionLoader;
import de.augmentia.oc.engine.core.wiring.AddonLoader;
import de.augmentia.oc.engine.core.wiring.ExtensionPorts;
import de.augmentia.oc.engine.core.wiring.StorageConfig;
import de.augmentia.oc.engine.core.wiring.StorageKind;
import de.augmentia.oc.engine.core.wiring.Stores;
import de.augmentia.oc.engine.core.wiring.ToolContributor;
import de.augmentia.oc.engine.core.wiring.ToolContributorContext;
import de.augmentia.oc.engine.core.wiring.ToolDependencies;
import de.augmentia.oc.engine.runtime.QocEngine.EngineConfig;
import de.augmentia.oc.engine.runtime.callback.AgentResolver;
import de.augmentia.oc.engine.runtime.callback.EventPublisher;
import de.augmentia.oc.engine.runtime.callback.TracerProvider;
import de.augmentia.oc.engine.runtime.compaction.Compaction;
import de.augmentia.oc.engine.runtime.compaction.CompactionService;
import de.augmentia.oc.engine.runtime.context.ContextBuilder;
import de.augmentia.oc.engine.runtime.execution.Coordinator;
import de.augmentia.oc.engine.runtime.execution.ExecutionOutcome;
import de.augmentia.oc.engine.runtime.execution.ExecutionRunner;
import de.augmentia.oc.engine.runtime.resilience.DecisionSupport;
import de.augmentia.oc.engine.runtime.resilience.DefaultPreflightChecker;
import de.augmentia.oc.engine.runtime.resilience.LlmTriageService;
import de.augmentia.oc.engine.runtime.resilience.LoopDetector;
import de.augmentia.oc.engine.runtime.resilience.NoOpTriageService;
import de.augmentia.oc.engine.runtime.resilience.PreflightChecker;
import de.augmentia.oc.engine.runtime.resilience.RetryPolicy;
import de.augmentia.oc.engine.runtime.resilience.TriageService;
import de.augmentia.oc.engine.runtime.resilience.WebhookAlerter;
import de.augmentia.oc.engine.runtime.session.core.SessionService;
import de.augmentia.oc.engine.runtime.skill.SkillCatalog;
import de.augmentia.oc.engine.runtime.skill.SkillFilterOptions;
import de.augmentia.oc.engine.runtime.step.Step;
import de.augmentia.oc.engine.runtime.tool.contrib.CoreToolContributor;
import de.augmentia.oc.engine.runtime.tool.registry.ToolRegistry;
import de.augmentia.oc.engine.runtime.tool.runtime.ToolAuthorizer;
import de.augmentia.oc.engine.runtime.tool.runtime.ToolRuntime;
import java.nio.file.Path;
import java.util.List;

/**
 * Construction of {@link QocEngine} instances.
 *
 * <p>Kept out of the facade so {@code QocEngine} stays focused on the public
 * API and the turn loop. The public factory methods on {@link QocEngine}
 * delegate here.</p>
 */
final class QocEngineFactory {

    private QocEngineFactory() {
    }

    private static java.util.List<ToolContributor> defaultContributors() {
        java.util.List<ToolContributor> result = new java.util.ArrayList<>();
        result.add(new CoreToolContributor());
        result.addAll(AddonLoader.load(
                ToolContributor.class));
        return java.util.List.copyOf(result);
    }

    /**
     * Creates a QocEngine with the given storage configuration.
     */
    static QocEngine create(Stores stores, StorageConfig config, Clock clock,
                                  boolean recoveryEnabled) {
        return create(stores, config, clock, recoveryEnabled, null);
    }

    /**
     * Creates a QocEngine with an optional provider adapter for LLM calls.
     */
    static QocEngine create(Stores stores, StorageConfig config, Clock clock,
                                  boolean recoveryEnabled,
                                  ProviderAdapter provider) {
        return create(stores, config, clock, recoveryEnabled, provider,
                EngineConfig.defaults(),
                EventPublisher.noop(), AgentResolver.noop(), TracerProvider.noop());
    }

    static QocEngine create(Stores stores, StorageConfig config, Clock clock,
                                  boolean recoveryEnabled,
                                  ProviderAdapter provider,
                                  EngineConfig engineConfig,
                                  EventPublisher eventPublisher,
                                  AgentResolver agentResolver,
                                  TracerProvider tracerProvider) {
        return create(stores, config, clock, recoveryEnabled, provider, engineConfig,
                eventPublisher, agentResolver, tracerProvider,
                ToolDependencies.none());
    }

    /**
     * Creates a QocEngine with an optional provider adapter for LLM calls.
     */
    static QocEngine create(Stores stores, StorageConfig config, Clock clock,
                                  boolean recoveryEnabled,
                                  ProviderAdapter provider,
                                  EngineConfig engineConfig,
                                  EventPublisher eventPublisher,
                                  AgentResolver agentResolver,
                                  TracerProvider tracerProvider,
                                  ToolDependencies toolDeps,
                                  ExtensionPorts extensionPorts) {
        return create(stores, config, clock, recoveryEnabled, provider, engineConfig,
                eventPublisher, agentResolver, tracerProvider, toolDeps, extensionPorts, null, null,
                (java.util.function.Function<java.nio.file.Path, ToolSnapshot>) null);
    }

    static QocEngine create(Stores stores, StorageConfig config, Clock clock,
                                  boolean recoveryEnabled,
                                  ProviderAdapter provider,
                                  EngineConfig engineConfig,
                                  EventPublisher eventPublisher,
                                  AgentResolver agentResolver,
                                  TracerProvider tracerProvider,
                                  ToolDependencies toolDeps,
                                  ExtensionPorts extensionPorts,
                                  java.util.List<ToolContributor> contributors) {
        return create(stores, config, clock, recoveryEnabled, provider, engineConfig,
                eventPublisher, agentResolver, tracerProvider, toolDeps, extensionPorts, contributors,
                null, (java.util.function.Function<java.nio.file.Path, ToolSnapshot>) null);
    }

    static QocEngine create(Stores stores, StorageConfig config, Clock clock,
                                  boolean recoveryEnabled,
                                  ProviderAdapter provider,
                                  EngineConfig engineConfig,
                                  EventPublisher eventPublisher,
                                  AgentResolver agentResolver,
                                  TracerProvider tracerProvider,
                                  ToolDependencies toolDeps,
                                  ExtensionPorts extensionPorts,
                                  java.util.List<ToolContributor> contributors,
                                  ContextBuilder contextBuilder) {
        return create(stores, config, clock, recoveryEnabled, provider, engineConfig,
                eventPublisher, agentResolver, tracerProvider, toolDeps, extensionPorts, contributors, contextBuilder,
                (java.util.function.Function<java.nio.file.Path, ToolSnapshot>) null);
    }

    static QocEngine create(Stores stores, StorageConfig config, Clock clock,
                                  boolean recoveryEnabled,
                                  ProviderAdapter provider,
                                  EngineConfig engineConfig,
                                  EventPublisher eventPublisher,
                                  AgentResolver agentResolver,
                                  TracerProvider tracerProvider,
                                  ToolDependencies toolDeps,
                                  ExtensionPorts extensionPorts,
                                  java.util.List<ToolContributor> contributors,
                                  ContextBuilder contextBuilder,
                                  java.util.function.Function<java.nio.file.Path, ToolSnapshot> toolSnapshotFactory) {
        if (stores == null) throw new IllegalArgumentException("stores must not be null");
        if (clock == null) throw new IllegalArgumentException("clock must not be null");
        Clock c = clock;
        StorageConfig cfg = config == null ? new StorageConfig(StorageKind.MEMORY) : config;

        SessionService sessionService = new SessionService(stores.journal(), stores.sessions(),
                stores.conversation(), c,
                session -> { /* no-op SessionWake */ }, stores.sessions()::removeInbox);
        sessionService.setDecisionModel(extensionPorts == null ? null : extensionPorts.decision());

        ExecutionRunner runner = (session, execution, scope) -> new ExecutionOutcome.Succeeded();

        Coordinator coordinator = new Coordinator(stores.claims(), stores.journal(), c, runner);

        // CompactionService (optional — requires provider)
        CompactionService compService = null;
        if (provider != null) {
            Compaction compaction =
                    new Compaction(stores.journal(), provider);
            compService = new CompactionService(
                    stores.journal(), stores.conversation(), stores.instructions(),
                    compaction, c, provider);
        }

        EngineConfig cfg2 = engineConfig == null ? EngineConfig.defaults() : engineConfig;

        // Resilience components
        RetryPolicy rPolicy =
                new RetryPolicy.Default();
        LoopDetector lDetector =
                new LoopDetector.Default();
        TriageService triageSvc =
                cfg2.triageEnabled()
                        ? new LlmTriageService(provider,
                                new ModelRef(
                                        ProviderId.create(),
                                        ModelId.create()))
                        : new NoOpTriageService();
        PreflightChecker preflightChk =
                cfg2.preflightEnabled()
                        ? new DefaultPreflightChecker(
                                java.net.http.HttpClient.newBuilder()
                                        .connectTimeout(java.time.Duration.ofSeconds(Math.max(1, cfg2.preflightTimeoutSeconds())))
                                        .build(),
                                java.time.Duration.ofSeconds(Math.max(1, cfg2.preflightTimeoutSeconds())),
                                java.time.Duration.ofSeconds(Math.max(0, cfg2.preflightTtlSeconds())),
                                cfg2.preflightDnsEnabled(), cfg2.preflightHttpCheckEnabled())
                        : null;
        WebhookAlerter webhookAlt =
                new WebhookAlerter.Default(cfg2.webhookUrl(), cfg2.webhookFormat());

        // Wrap resilience components with the optional DecisionModel (fail-open).
        DecisionModel dm =
                extensionPorts == null ? null : extensionPorts.decision();
        DecisionSupport decisionSupport = null;
        for (DecisionSupport candidate
                : AddonLoader.load(
                        DecisionSupport.class)) {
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
        ContextBuilder cb;
        if (contextBuilder != null) {
            cb = contextBuilder;
        } else {
            SkillCatalog skillCatalog =
                    SkillCatalog.empty();
            InstructionLoader instructionLoader =
                    InstructionLoader.none();
            cb = new ContextBuilder(
                    stores.conversation(), skillCatalog, instructionLoader,
                    Option.none(),
                    SkillFilterOptions.defaults(),
                    ContextBuilder.leastPrivilegeDefaults());
        }
        cb.setDecisionModel(dm);

        // ToolRegistry with basic file tools (without security/permission checks)
        java.nio.file.Path workspacePath = (toolDeps != null && toolDeps.workspacePath() != null)
                ? toolDeps.workspacePath()
                : java.nio.file.Path.of(".").toAbsolutePath().normalize();

        PermissionGate noOpGate = request -> {};

        ToolRegistry registry =
                new ToolRegistry();

        ToolDependencies safeToolDeps =
                toolDeps == null
                        ? ToolDependencies.none()
                        : toolDeps;
        ExtensionPorts safeExtensionPorts =
                extensionPorts == null
                        ? ExtensionPorts.defaults()
                        : extensionPorts;

        ToolContributorContext contributorContext =
                new ToolContributorContext(
                        stores, safeToolDeps, safeExtensionPorts, workspacePath, noOpGate);

        java.util.List<ToolContributor> activeContributors =
                contributors == null
                        ? defaultContributors()
                        : contributors;
        for (ToolContributor contributor : activeContributors) {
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

        java.util.List<Rule> allowAll = java.util.List.of(
                new Rule("*", "*", Effect.ALLOW));
        ToolSnapshot ts = registry.snapshot(allowAll);

        // Step (with provider, if available)
        Step st = null;
        if (provider != null) {
            Hooks noopHooks = new Hooks() {
                public ToolCall beforeToolCall(
                        ToolContext context,
                        ToolCall call) { return call; }
                public ToolResult afterToolCall(
                        ToolContext context,
                        ToolResult result) { return result; }
            };
            ToolRuntime toolRuntime =
                    new ToolRuntime(
                            ts, ToolAuthorizer.defaultAuthorizer(),
                            request -> { /* no-op permission gate */ },
                            noopHooks, stores.toolOutputs(), stores.toolCache(), 30);
            st = new Step(provider, toolRuntime);
        }

        // ModelInfo (default)
        ModelInfo mi = new ModelInfo(
                ModelId.create(),
                ProviderId.create(),
                java.util.List.of(),
                new ModelInfo.ModelLimits(cfg2.contextWindow(), 4096),
                new ModelInfo.CostModel(
                        Money.zero(),
                        Money.zero(),
                        Money.zero(),
                        Money.zero()),
                new ModelInfo.ModelCapabilities(
                        java.util.List.of(), java.util.List.of()),
                Option.none(),
                Option.none());

        QocEngine result = new QocEngine(stores, extensionPorts, cfg, c, sessionService, coordinator, recoveryEnabled, provider,
                cfg2,
                rPolicy, lDetector, triageSvc, preflightChk, webhookAlt,
                eventPublisher, agentResolver, tracerProvider, compService, cb, st, null, ts, mi);
        if (toolSnapshotFactory != null) result.setToolSnapshotFactory(toolSnapshotFactory);
        return result;
    }

    /**
     * Convenience overload without explicit extension ports (all no-op).
     */
    static QocEngine create(Stores stores, StorageConfig config, Clock clock,
                                  boolean recoveryEnabled,
                                  ProviderAdapter provider,
                                  EngineConfig engineConfig,
                                  EventPublisher eventPublisher,
                                  AgentResolver agentResolver,
                                  TracerProvider tracerProvider,
                                  ToolDependencies toolDeps) {
        return create(stores, config, clock, recoveryEnabled, provider, engineConfig,
                eventPublisher, agentResolver, tracerProvider, toolDeps,
                ExtensionPorts.defaults());
    }

}
