package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.adapter.sql.McpServerPersistence;
import de.augmentia.oc.engine.http.tool.QuarkusToolContext;

import de.augmentia.oc.engine.core.contract.provider.ModelEvent;
import de.augmentia.oc.engine.runtime.provider.client.HttpProviderAdapter;
import de.augmentia.oc.engine.core.contract.provider.OutcomePayload;
import de.augmentia.oc.engine.core.contract.provider.ModelInfo;
import de.augmentia.oc.engine.core.contract.provider.Modality;
import de.augmentia.oc.engine.core.contract.provider.Choice;
import de.augmentia.oc.engine.core.contract.tool.Hooks;
import de.augmentia.oc.engine.core.contract.tool.ToolContext;
import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.contract.tool.ToolCall;
import de.augmentia.oc.engine.core.contract.tool.ToolOutcome;
import de.augmentia.oc.engine.core.contract.tool.ToolResult;
import de.augmentia.oc.engine.core.contract.tool.ToolSnapshot;
import de.augmentia.oc.engine.core.event.ContractCodec;
import de.augmentia.oc.engine.core.json.Json;
import de.augmentia.oc.engine.core.event.EventCodec;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.json.Schema;
import de.augmentia.oc.engine.core.eval.PromptLoader;
import de.augmentia.oc.engine.core.model.*;
import de.augmentia.oc.engine.core.model.Content;
import de.augmentia.oc.engine.core.contract.permission.PermissionRequest;
import de.augmentia.oc.engine.core.contract.permission.Reply;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.oc.engine.runtime.permission.engine.ReplyOutcome;
import de.augmentia.oc.engine.core.model.SessionEvent;
import de.augmentia.oc.engine.core.model.EventDraft;
import de.augmentia.oc.engine.core.model.Seq;
import de.augmentia.oc.engine.core.model.ShellInfo;
import de.augmentia.oc.engine.core.port.store.ConversationStore;
import de.augmentia.oc.engine.runtime.tool.fs.FileAccess;
import de.augmentia.oc.engine.runtime.tool.fs.DeleteTool;
import de.augmentia.oc.engine.adapter.fs.CachedFileSystem;
import de.augmentia.oc.engine.adapter.fs.NioFileSystem;
import de.augmentia.oc.engine.adapter.fs.NioInstructionLoader;
import de.augmentia.oc.engine.adapter.net.JdkHttpTransport;
import de.augmentia.oc.engine.adapter.process.JdkProcessRunner;
import de.augmentia.oc.engine.adapter.process.SandboxedProcessRunner;
import de.augmentia.oc.engine.core.port.world.ProcessRunner;
import de.augmentia.oc.engine.core.shell.SandboxMode;
import de.augmentia.oc.engine.adapter.sql.*;
import de.augmentia.oc.engine.adapter.sqlite.*;
import de.augmentia.oc.engine.adapter.time.SystemClock;
import de.augmentia.oc.engine.core.model.Effect;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.ToolName;
import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.ApprovalResult;
import de.augmentia.oc.engine.core.model.CompactionReason;
import de.augmentia.oc.engine.core.model.Rule;
import de.augmentia.oc.engine.runtime.tool.fs.EditTool;
import de.augmentia.oc.engine.runtime.tool.fs.GlobTool;
import de.augmentia.oc.engine.runtime.tool.fs.GrepTool;
import de.augmentia.oc.engine.runtime.tool.fs.PatchTool;
import de.augmentia.oc.engine.runtime.tool.fs.ReadTool;
import de.augmentia.oc.engine.runtime.observability.CorrelationContext;
import de.augmentia.oc.engine.runtime.resilience.LoopDetector;
import de.augmentia.oc.engine.runtime.tool.shell.ProcessRegistry;
import de.augmentia.oc.engine.runtime.tool.shell.ProcessTool;
import de.augmentia.oc.engine.runtime.tool.shell.ShellTool;
import de.augmentia.oc.engine.runtime.tool.subagent.BackgroundTasks;
import de.augmentia.oc.engine.runtime.tool.subagent.SubagentRunner;
import de.augmentia.oc.engine.runtime.tool.subagent.SubagentTool;
import de.augmentia.oc.engine.runtime.tool.subagent.TaskTool;
import de.augmentia.oc.engine.runtime.tool.fs.WriteTool;
import de.augmentia.oc.engine.runtime.tool.registry.ToolRegistry;
import de.augmentia.oc.engine.runtime.permission.engine.PermissionEngine;
import de.augmentia.oc.engine.runtime.tool.mcp.McpInstructions;
import de.augmentia.oc.engine.runtime.tool.mcp.McpServerManager;
import de.augmentia.oc.engine.runtime.tool.mcp.McpResourceTools;
import de.augmentia.oc.engine.runtime.tool.meta.QuestionTool;
import de.augmentia.oc.engine.runtime.tool.meta.SessionTools;
import de.augmentia.oc.engine.runtime.tool.meta.TodoTool;
import de.augmentia.oc.engine.core.port.runtime.Clock;
import de.augmentia.oc.engine.core.port.human.PolicySource;
import de.augmentia.oc.engine.core.port.store.*;
import de.augmentia.oc.engine.core.port.store.SessionStore;
import de.augmentia.oc.engine.core.port.world.FileSystem;
import de.augmentia.oc.engine.core.port.world.InstructionLoader;
import de.augmentia.oc.engine.core.port.runtime.SessionWake;
import de.augmentia.oc.engine.runtime.context.AgentProfile;
import de.augmentia.oc.engine.runtime.context.ContextBuilder;
import de.augmentia.oc.engine.runtime.context.ContextSize;
import de.augmentia.oc.engine.runtime.context.Prepared;
import de.augmentia.oc.engine.runtime.context.TitleGenerator;
import de.augmentia.oc.engine.runtime.command.CommandLoader;
import de.augmentia.oc.engine.runtime.compaction.Compaction;
import de.augmentia.oc.engine.runtime.compaction.CompactionService;
import de.augmentia.oc.engine.runtime.session.revert.Revert;
import de.augmentia.oc.engine.runtime.session.revert.RevertResult;
import de.augmentia.oc.engine.runtime.session.core.SessionRetention;
import de.augmentia.oc.engine.runtime.session.core.SessionService;
import de.augmentia.oc.engine.runtime.skill.SkillCatalog;
import de.augmentia.oc.engine.runtime.skill.SkillParser;
import de.augmentia.oc.engine.runtime.skill.SkillScanner;
import de.augmentia.oc.engine.runtime.tool.skill.SkillTool;
import de.augmentia.oc.engine.runtime.tool.structured.SubmitResult;
import de.augmentia.oc.engine.runtime.step.Step;
import de.augmentia.oc.engine.runtime.step.StepResult;
import de.augmentia.oc.engine.runtime.step.SubmittedResult;
import de.augmentia.oc.engine.core.contract.permission.PermissionGate;
import de.augmentia.oc.engine.core.eval.PermissionCheck;
import de.augmentia.oc.engine.runtime.tool.runtime.ToolAuthorizer;
import de.augmentia.oc.engine.runtime.tool.skill.SkillAuthorizer;
import de.augmentia.oc.engine.runtime.skill.SkillFilterOptions;
import de.augmentia.oc.engine.runtime.skill.SkillSelection;
import de.augmentia.oc.engine.runtime.tool.runtime.ToolRuntime;
import de.augmentia.oc.engine.runtime.tool.undo.UndoSupport;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import org.jboss.logging.Logger;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Scope;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Wiring of the engine for the Quarkus outer skin (M14). */
@ApplicationScoped
public class Engine {

    @Inject
    jakarta.enterprise.inject.Instance<DataSource> dataSourceInstance;

    private DataSource dataSource;
    private boolean memoryMode;

    @Inject
    EngineMetrics metrics;

    @Inject
    HttpMemoryEmbeddingProvider memoryEmbeddingProvider;

    @Inject
    EmailHitlChannel emailHitlChannel;

    @Inject
    de.augmentia.oc.engine.core.contract.provider.ProviderAdapter provider;

    @Inject
    EventBus eventBus;

    @Inject
    AgentCatalogue agentCatalogue;

    @Inject
    jakarta.enterprise.inject.Instance<de.augmentia.oc.engine.http.spi.WorkflowAgentProvider> workflowAgentProviderInstance;

    @Inject
    jakarta.enterprise.inject.Instance<de.augmentia.oc.engine.http.spi.WorkflowLifecycle> workflowLifecycleInstance;

    @Inject
    de.augmentia.oc.engine.http.security.PrincipalContext principalContext;

    static final Logger LOG = Logger.getLogger(Engine.class);

    /** Per-session LLM call counter. */
    private final java.util.concurrent.ConcurrentHashMap<SessionId, java.util.concurrent.atomic.AtomicInteger> llmCallCounts =
            new java.util.concurrent.ConcurrentHashMap<>();

    @Inject
    jakarta.enterprise.inject.Instance<Tracer> tracerInstance;

    @Inject
    EngineConfig config;

    @Inject
    @ConfigProperty(name = "engine.background.events.enabled", defaultValue = "true")
    boolean backgroundEventsEnabled;

    @Inject
    @ConfigProperty(name = "engine.background.wait-max-seconds", defaultValue = "300")
    int backgroundWaitMaxSeconds;

    @Inject
    @ConfigProperty(name = "engine.storage", defaultValue = "postgres")
    String storageKind;

    @ConfigProperty(name = "engine.cache.session-id-header", defaultValue = "x-opencode-session")
    String cacheSessionIdHeaderProperty;

    @Inject
    @ConfigProperty(name = "engine.security.tool-token.enabled", defaultValue = "false")
    boolean toolTokenEnabled;

    @Inject
    @ConfigProperty(name = "engine.security.tool-token.signing-key", defaultValue = "disabled")
    String toolTokenSigningKey;

    @Inject
    @ConfigProperty(name = "engine.db.kind", defaultValue = "postgresql")
    String dbKind;

    @Inject
    @ConfigProperty(name = "engine.recovery.enabled", defaultValue = "true")
    boolean recoveryEnabled;

    @Inject
    @ConfigProperty(name = "engine.permission.default", defaultValue = "least-privilege")
    String permissionDefault;

    @Inject
    @ConfigProperty(name = "engine.permissions.defaults.path")
    java.util.Optional<String> permissionDefaultsPathProperty;

    @Inject
    @ConfigProperty(name = "engine.model.context-limit", defaultValue = "512000")
    int modelContextLimit;

    @Inject
    @ConfigProperty(name = "engine.model.output-limit", defaultValue = "128000")
    int modelOutputLimit;


    @Inject
    @ConfigProperty(name = "engine.question.timeout-seconds", defaultValue = "259200")
    int questionTimeoutSeconds;

    @Inject
    @ConfigProperty(name = "engine.question.auto-retry", defaultValue = "false")
    boolean questionAutoRetry;

    @Inject
    @ConfigProperty(name = "engine.question.max-retries", defaultValue = "1")
    int questionMaxRetries;

    @Inject
    @ConfigProperty(name = "engine.permission.ask-mode", defaultValue = "deny")
    String permissionAskMode;

    @Inject
    @ConfigProperty(name = "engine.firecrawl.api-key")
    java.util.Optional<String> firecrawlApiKey;

    @Inject
    @ConfigProperty(name = "engine.firecrawl.endpoint", defaultValue = "https://mcp.firecrawl.dev/v2/mcp")
    String firecrawlEndpoint;

    @Inject
    @ConfigProperty(name = "engine.email.enabled", defaultValue = "true")
    boolean emailEnabled;

    @Inject
    @ConfigProperty(name = "engine.email.read-enabled", defaultValue = "true")
    boolean emailReadEnabled;

    @Inject
    @ConfigProperty(name = "engine.email.move-enabled", defaultValue = "true")
    boolean emailMoveEnabled;

    @Inject
    @ConfigProperty(name = "engine.email.attachments-enabled", defaultValue = "false")
    boolean emailAttachmentsEnabled;

    @Inject
    @ConfigProperty(name = "engine.email.allowed-recipients")
    java.util.Optional<String> emailAllowedRecipients;

    @Inject
    @ConfigProperty(name = "engine.email.max-recipients", defaultValue = "10")
    int emailMaxRecipients;

    @Inject
    @ConfigProperty(name = "engine.email.max-attachments", defaultValue = "5")
    int emailMaxAttachments;

    @Inject
    @ConfigProperty(name = "engine.email.max-attachment-bytes", defaultValue = "10485760")
    long emailMaxAttachmentBytes;

    @Inject
    @ConfigProperty(name = "engine.email.max-body-chars", defaultValue = "50000")
    int emailMaxBodyChars;

    @Inject
    @ConfigProperty(name = "engine.email.max-subject-chars", defaultValue = "200")
    int emailMaxSubjectChars;

    @Inject
    @ConfigProperty(name = "engine.email.max-per-hour", defaultValue = "20")
    int emailMaxPerHour;

    @Inject
    @ConfigProperty(name = "engine.email.imap-host", defaultValue = "")
    java.util.Optional<String> emailImapHost;

    @Inject
    @ConfigProperty(name = "engine.email.imap-port", defaultValue = "993")
    int emailImapPort;

    @Inject
    @ConfigProperty(name = "engine.email.imap-ssl", defaultValue = "true")
    boolean emailImapSsl;

    @Inject
    @ConfigProperty(name = "engine.email.imap-starttls", defaultValue = "true")
    boolean emailImapStarttls;

    @Inject
    @ConfigProperty(name = "engine.email.imap-user", defaultValue = "")
    java.util.Optional<String> emailImapUser;

    @Inject
    @ConfigProperty(name = "engine.email.imap-password", defaultValue = "")
    java.util.Optional<String> emailImapPassword;

    @Inject
    @ConfigProperty(name = "engine.email.smtp-host", defaultValue = "")
    java.util.Optional<String> emailSmtpHost;

    @Inject
    @ConfigProperty(name = "engine.email.smtp-port", defaultValue = "587")
    int emailSmtpPort;

    @Inject
    @ConfigProperty(name = "engine.email.smtp-starttls", defaultValue = "true")
    boolean emailSmtpStarttls;

    @Inject
    @ConfigProperty(name = "engine.email.smtp-user", defaultValue = "")
    java.util.Optional<String> emailSmtpUser;

    @Inject
    @ConfigProperty(name = "engine.email.smtp-password", defaultValue = "")
    java.util.Optional<String> emailSmtpPassword;

    @Inject
    @ConfigProperty(name = "engine.instance.mode", defaultValue = "single")
    String instanceMode;

    @ConfigProperty(name = "engine.session.retention-days", defaultValue = "7")
    long sessionRetentionDays;

    @ConfigProperty(name = "engine.audit.retention-days", defaultValue = "2")
    long auditRetentionDays;

    @Inject
    @ConfigProperty(name = "engine.shell.sandbox.enabled", defaultValue = "true")
    boolean shellSandboxEnabled;

    @Inject
    @ConfigProperty(name = "engine.shell.sandbox.mode", defaultValue = "workspace-write")
    String shellSandboxMode;

    @Inject
    @ConfigProperty(name = "engine.shell.sandbox.uid", defaultValue = "-1")
    int shellSandboxUid;

    @Inject
    @ConfigProperty(name = "engine.shell.sandbox.gid", defaultValue = "-1")
    int shellSandboxGid;

    @Inject
    @ConfigProperty(name = "engine.provider.retry.max-attempts", defaultValue = "3")
    int retryMaxAttempts;

    @Inject
    @ConfigProperty(name = "engine.provider.retry.delay1-seconds", defaultValue = "10")
    long retryDelay1Seconds;

    @Inject
    @ConfigProperty(name = "engine.provider.retry.delay2-seconds", defaultValue = "30")
    long retryDelay2Seconds;

    @Inject
    @ConfigProperty(name = "engine.provider.api-key", defaultValue = "demo-key")
    String providerApiKey;

    @Inject
    @ConfigProperty(name = "engine.preflight.enabled", defaultValue = "true")
    boolean preflightEnabled;

    @Inject
    @ConfigProperty(name = "engine.preflight.ttl-seconds", defaultValue = "60")
    long preflightTtlSeconds;

    @Inject
    @ConfigProperty(name = "engine.preflight.timeout-seconds", defaultValue = "5")
    long preflightTimeoutSeconds;

    @Inject
    @ConfigProperty(name = "engine.preflight.dns.enabled", defaultValue = "true")
    boolean preflightDnsEnabled;

    @Inject
    @ConfigProperty(name = "engine.preflight.http-check.enabled", defaultValue = "true")
    boolean preflightHttpCheckEnabled;

    @Inject
    @ConfigProperty(name = "engine.step.timeout-seconds", defaultValue = "30")
    long stepTimeoutSeconds;

    @Inject
    @ConfigProperty(name = "engine.loop.detection.threshold", defaultValue = "5")
    int loopDetectionThreshold;

    @Inject
    @ConfigProperty(name = "engine.triage.enabled", defaultValue = "false")
    boolean triageEnabled;

    @Inject
    @ConfigProperty(name = "engine.triage.max-attempts", defaultValue = "3")
    int triageMaxAttempts;

    @Inject
    @ConfigProperty(name = "engine.webhook.enabled", defaultValue = "false")
    boolean webhookEnabled;

    @Inject
    @ConfigProperty(name = "engine.webhook.url", defaultValue = "none")
    String webhookUrl;

    @Inject
    @ConfigProperty(name = "engine.webhook.format", defaultValue = "generic")
    String webhookFormat;

    @Inject
    @ConfigProperty(name = "engine.shell.sandbox.bwrap", defaultValue = "bwrap")
    String shellSandboxBwrap;

    @Inject
    @ConfigProperty(name = "engine.shell.sandbox.env-allowlist", defaultValue = "PATH,HOME,LANG,LC_ALL,LC_CTYPE,TMPDIR,TERM")
    String shellSandboxEnvAllowlist;

    @Inject
    @ConfigProperty(name = "engine.shell.sandbox.extraWritable", defaultValue = "")
    java.util.Optional<String> shellSandboxExtraWritable;

    @Inject
    @ConfigProperty(name = "engine.revert.snapshot.enabled", defaultValue = "true")
    boolean revertSnapshotEnabled;

    @Inject
    @ConfigProperty(name = "engine.instructions.enabled", defaultValue = "true")
    boolean instructionsEnabled;

    @Inject
    @ConfigProperty(name = "engine.instructions.load-global", defaultValue = "false")
    boolean instructionsLoadGlobal;

    @Inject
    @ConfigProperty(name = "engine.instructions.load-ancestors", defaultValue = "true")
    boolean instructionsLoadAncestors;

    @Inject
    @ConfigProperty(name = "engine.instructions.max-bytes", defaultValue = "32768")
    int instructionsMaxBytes;

    @Inject
    @ConfigProperty(name = "engine.addon.skills.enabled", defaultValue = "false")
    boolean skillsAddonEnabled;

    @Inject
    @ConfigProperty(name = "engine.skills.enabled", defaultValue = "false")
    boolean skillsEnabledProperty;

    @Inject
    @ConfigProperty(name = "engine.skills.load-global", defaultValue = "false")
    boolean skillsLoadGlobal;

    @Inject
    @ConfigProperty(name = "engine.skills.load-workspace", defaultValue = "true")
    boolean skillsLoadWorkspace;

    @Inject
    @ConfigProperty(name = "engine.skills.load-qoc-config", defaultValue = "false")
    boolean skillsLoadQocConfig;

    @Inject
    @ConfigProperty(name = "engine.skills.workspace-only", defaultValue = "false")
    boolean skillsWorkspaceOnly;

    @Inject
    @ConfigProperty(name = "engine.skills.roots", defaultValue = "")
    java.util.Optional<String> skillsRootsProperty;

    @Inject
    @ConfigProperty(name = "engine.qoc-config.dir", defaultValue = "")
    java.util.Optional<String> qocConfigDirProperty;

    @Inject
    WebApprovalSource approvalSource;

    @Inject
    DurableApprovalSource durableApprovalSource;

    @Inject
    @ConfigProperty(name = "engine.approval.async-enabled", defaultValue = "false")
    boolean asyncApprovalEnabled;

    @Inject
    DurableQuestionSource questionSource;

    private TodoTool todoTool;

    private Clock clock;
    private Journal journal;
    private ConversationStore conversation;
    private SessionStore sessions;
    private SessionService sessionService;
    private SessionTreeService sessionTreeService;
    private de.augmentia.oc.engine.runtime.QocEngine qocEngine;

    @jakarta.inject.Inject
    QuarkusAddonRegistry addonRegistry;

    @jakarta.inject.Inject
    jakarta.enterprise.inject.Instance<de.augmentia.oc.engine.core.port.runtime.MemoryPurgeHook> memoryPurgeHooks;

    public de.augmentia.oc.engine.runtime.QocEngine qocEngine() { return qocEngine; }

    public java.util.Map<String, Long> resilienceMetrics() {
        if (qocEngine == null) return java.util.Map.of();
        try { return qocEngine.resilienceMetrics(); }
        catch (RuntimeException e) { return java.util.Map.of(); }
    }

/** Lightweight LLM text completion for workflow generation (and similar). */
public String generateText(String prompt) {
    if (prompt == null || prompt.isBlank()) return "";
    int maxPrompt = Math.max(1000, helperLlmMaxPromptChars);
    if (prompt.length() > maxPrompt) {
        throw new IllegalArgumentException(
                "prompt exceeds helper LLM limit: " + prompt.length() + " > " + maxPrompt);
    }
    if (provider == null) return "";
    if (helperLlmSlots == null || !helperLlmSlots.tryAcquire()) {
        throw new IllegalStateException("LLM helper capacity exhausted");
    }
    try {
    String modelId = (config == null || config.model() == null || config.model().isBlank())
            ? "gpt-4o-mini" : config.model();
    de.augmentia.oc.engine.core.model.ModelRef modelRef =
            new de.augmentia.oc.engine.core.model.ModelRef(
                    de.augmentia.oc.engine.core.model.ProviderId.create(),
                    de.augmentia.oc.engine.core.model.ModelId.create());
    de.augmentia.oc.engine.core.model.SessionId genSession = de.augmentia.oc.engine.core.model.SessionId.create();
    java.util.Map<String, String> cacheHeaders = de.augmentia.oc.engine.core.eval.CacheAffinity.headers(
            de.augmentia.oc.engine.core.eval.CacheAffinity.affinity(genSession,
                    de.augmentia.oc.engine.core.model.Option.none(),
                    de.augmentia.oc.engine.core.model.Option.none()));
    java.util.List<de.augmentia.oc.engine.core.contract.provider.ModelEvent> events = streamHelper(
            new de.augmentia.oc.engine.core.contract.provider.ModelRequest(
                    modelRef, java.util.List.of(),
                    java.util.List.of(new de.augmentia.oc.engine.core.contract.provider.ModelMessage.User(
                            java.util.List.of(new de.augmentia.oc.engine.core.contract.provider.ModelContent.Text(prompt)))),
                    java.util.List.of(),
                    de.augmentia.oc.engine.core.model.Option.none(),
                    new de.augmentia.oc.engine.core.contract.provider.GenerationOptions(
                            de.augmentia.oc.engine.core.model.Option.none(),
                            de.augmentia.oc.engine.core.model.Option.some(Math.max(1, helperLlmMaxTokens)),
                            de.augmentia.oc.engine.core.model.Option.none(), java.util.List.of()),
                    java.util.Map.of(), cacheHeaders,
                    de.augmentia.oc.engine.core.model.Option.none()));
    StringBuilder sb = new StringBuilder();
    String ended = null;
    for (de.augmentia.oc.engine.core.contract.provider.ModelEvent e : events) {
        if (e instanceof de.augmentia.oc.engine.core.contract.provider.ModelEvent.TextDelta d) {
            sb.append(d.text());
        } else if (e instanceof de.augmentia.oc.engine.core.contract.provider.ModelEvent.TextEnded te) {
            ended = te.text();
        }
    }
    String result = sb.length() > 0 ? sb.toString() : (ended == null ? "" : ended);
    return result.trim();
    } finally {
        helperLlmSlots.release();
    }
}

    /**
     * Runs a blocking provider stream on a virtual thread and fails the helper
     * call after {@code engine.helper-llm.timeout-seconds} instead of pinning the
     * request thread indefinitely.
     */
    private java.util.List<de.augmentia.oc.engine.core.contract.provider.ModelEvent> streamHelper(
            de.augmentia.oc.engine.core.contract.provider.ModelRequest request) {
        long timeout = Math.max(1, helperLlmTimeoutSeconds);
        java.util.concurrent.ExecutorService executor = java.util.concurrent.Executors
                .newVirtualThreadPerTaskExecutor();
        try {
            java.util.concurrent.Future<java.util.List<de.augmentia.oc.engine.core.contract.provider.ModelEvent>> future =
                    executor.submit(() -> provider.stream(request).toList());
            try {
                return future.get(timeout, java.util.concurrent.TimeUnit.SECONDS);
            } catch (java.util.concurrent.TimeoutException e) {
                future.cancel(true);
                throw new IllegalStateException("LLM helper timed out after " + timeout + "s");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("LLM helper interrupted");
            } catch (java.util.concurrent.ExecutionException e) {
                throw new IllegalStateException("LLM helper failed: " + e.getCause(), e.getCause());
            }
        } finally {
            executor.shutdownNow();
        }
    }

    private de.augmentia.oc.engine.core.wiring.Stores storesField;
    private de.augmentia.oc.engine.core.wiring.StorageConfig storageConfigField;
    private ContextBuilder contextBuilder;
    private CommandLoader commandLoader;
    SkillCatalog skillCatalog = SkillCatalog.empty();
    private TitleGenerator titleGenerator;
    private Step step;

    // Resilience components (Phase 1)
    private de.augmentia.oc.engine.runtime.resilience.PreflightChecker preflightChecker;
    private de.augmentia.oc.engine.runtime.resilience.ErrorClassifier errorClassifier;
    private de.augmentia.oc.engine.runtime.resilience.RetryPolicy retryPolicy;
    private de.augmentia.oc.engine.runtime.resilience.LoopDetector loopDetector;
    private de.augmentia.oc.engine.runtime.resilience.TriageService triageService;
    private de.augmentia.oc.engine.runtime.resilience.WebhookAlerter webhookAlerter;
    private ToolSnapshot toolSnapshot;
    private ToolRegistry registry;
    private InstructionLoader instructionLoader = InstructionLoader.none();
    private PermissionGate permissionGate;
    private ToolOutputStore toolOutput;
    private ToolRuntime toolRuntime;
    private UndoSupport undoSupport;
    private final java.util.concurrent.atomic.AtomicReference<ToolRuntime> toolRuntimeRef =
            new java.util.concurrent.atomic.AtomicReference<>();
    private de.augmentia.oc.engine.core.port.store.SessionWorkspaceStore sessionWorkspaces;
    private de.augmentia.oc.engine.core.port.store.ToolResultCache toolResultCache;
    private String instanceId;
    private final java.util.Map<SessionId, String> pausedPrompts = new java.util.concurrent.ConcurrentHashMap<>();
    @Inject
    private Hooks toolHooks = noopHooks();
    @Inject
    private de.augmentia.oc.engine.guardrail.GuardrailHooks guardrailHooks;
    @Inject
    ToolAuthorizer toolAuthorizer;
    private ToolAuthorizer effectiveAuthorizer;
    @Inject
    A2AConfig a2aConfig;
    private ModelRef modelRef;
    private FileSystem fileSystem;
    private Path workspacePath;
    private Path workspaceBase;
    private WorkspaceFileService workspaceFileService;
    private AgentCatalogueService agentCatalogueService;

    private CredentialStore credentialStore;
    private InstructionStore instructions;
    private CompactionService compaction;
    private McpRegistry mcp;

    public McpRegistry mcp() {
        return mcp;
    }
    private List<Rule> allowAll;
    private SubagentTool subagentTool;
    private ProcessRegistry processRegistry;
    private PermissionEngine permissionEngine;
    private SessionRetention sessionRetention;
    private RetentionService retentionService;
    private SnapshotStore snapshots;
    private SnapshotStore storageSnapshots;
    private Revert revert;
    private SnapshotService snapshotService;
    /** Roles captured at session creation for subagent authorization. */
    private final java.util.concurrent.ConcurrentHashMap<SessionId, List<String>> sessionRoles =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final EventCodec codec = EventCodec.standard();
    private final java.util.concurrent.ConcurrentHashMap<SessionId, Thread> running =
            new java.util.concurrent.ConcurrentHashMap<>();
    /** Runtime-owned registry of parent/child subagent sessions. */
    private final de.augmentia.oc.engine.runtime.tool.subagent.SubagentSessionRegistry subagentRegistry =
            new de.augmentia.oc.engine.runtime.tool.subagent.InMemorySubagentSessionRegistry();
    /** Bounded prompt admission: overload degrades to BUSY instead of OOM. */
    private java.util.concurrent.Semaphore promptSlots;
    private java.util.concurrent.Semaphore helperLlmSlots;

    @ConfigProperty(name = "engine.helper-llm.max-concurrent", defaultValue = "2")
    int helperLlmMaxConcurrent;

    @ConfigProperty(name = "engine.helper-llm.timeout-seconds", defaultValue = "60")
    long helperLlmTimeoutSeconds;

    @ConfigProperty(name = "engine.helper-llm.max-prompt-chars", defaultValue = "100000")
    int helperLlmMaxPromptChars;

    @ConfigProperty(name = "engine.helper-llm.max-tokens", defaultValue = "4096")
    int helperLlmMaxTokens;

    @ConfigProperty(name = "engine.max.concurrent.prompts", defaultValue = "16")
    int maxConcurrentPrompts;

    @ConfigProperty(name = "engine.turn.max.tool-calls", defaultValue = "64")
    int maxTurnToolCalls;

    @ConfigProperty(name = "engine.workflow.command-policy.enabled", defaultValue = "true")
    boolean workflowCommandPolicyEnabled;

    @ConfigProperty(name = "engine.factory.enabled", defaultValue = "true")
    boolean factoryEnabled;

    @ConfigProperty(name = "engine.workflow.command-allowlist")
    java.util.Optional<String> workflowCommandAllowlist;

    /** Cumulative turn token budget; 0 disables the limit. */
    @ConfigProperty(name = "engine.turn.max.tokens", defaultValue = "0")
    long maxTurnTokens;

    @ConfigProperty(name = "engine.turn.max.wall-minutes", defaultValue = "30")
    long maxTurnWallMinutes;

    /**
     * Fraction of the model context window that triggers proactive compaction
     * before the next LLM call (measured provider tokens, no estimation).
     * {@code 0} disables proactive compaction; the reactive overflow path stays.
     */
    @ConfigProperty(name = "engine.compaction.threshold", defaultValue = "0.7")
    double compactionThreshold;

    @ConfigProperty(name = "engine.memory.max-bytes", defaultValue = "314572800")
    long memoryMaxBytes;

    @ConfigProperty(name = "engine.workflow.max-steps", defaultValue = "100")
    int workflowMaxSteps;

    @ConfigProperty(name = "engine.workflow.node-max-repetitions", defaultValue = "13")
    int workflowNodeMaxRepetitions;

    // Decision Layer (ext-04, optional)
    @ConfigProperty(name = "engine.decision.enabled", defaultValue = "false")
    boolean decisionEnabled;

    @ConfigProperty(name = "engine.decision.base-url", defaultValue = "https://api.typesafe.ai")
    String decisionBaseUrl;

    @ConfigProperty(name = "engine.decision.model", defaultValue = "jev-latest")
    String decisionModel;

    @ConfigProperty(name = "engine.decision.api-key", defaultValue = "")
    java.util.Optional<String> decisionApiKey;

    @ConfigProperty(name = "engine.decision.timeout-seconds", defaultValue = "5")
    int decisionTimeoutSeconds;

    @ConfigProperty(name = "engine.decision.max-retries", defaultValue = "2")
    int decisionMaxRetries;

    // Memory (ext-03, optional)
    @ConfigProperty(name = "engine.memory.enabled", defaultValue = "false")
    boolean memoryEnabled;

    private de.augmentia.oc.engine.core.port.store.MemoryStore sharedMemoryStore;
    private ScheduledExecutorService memoryMaintenance;
    private ProjectionDriftMonitor projectionDriftMonitor;

    @ConfigProperty(name = "engine.projection.startup-check.enabled", defaultValue = "true")
    boolean projectionStartupCheckEnabled;

    @ConfigProperty(name = "engine.projection.startup-check.auto-rebuild", defaultValue = "true")
    boolean projectionStartupAutoRebuild;

    @ConfigProperty(name = "engine.projection.monitor.enabled", defaultValue = "false")
    boolean projectionMonitorEnabled;

    @ConfigProperty(name = "engine.projection.monitor.interval-seconds", defaultValue = "900")
    long projectionMonitorIntervalSeconds;

    @ConfigProperty(name = "engine.projection.monitor.startup-delay-seconds", defaultValue = "15")
    long projectionMonitorStartupDelaySeconds;

    @ConfigProperty(name = "engine.projection.monitor.limit", defaultValue = "100")
    int projectionMonitorLimit;

    @ConfigProperty(name = "engine.projection.monitor.auto-rebuild", defaultValue = "false")
    boolean projectionMonitorAutoRebuild;

    @ConfigProperty(name = "engine.memory.backend", defaultValue = "auto")
    String memoryBackend;

    @ConfigProperty(name = "engine.memory.max-facts", defaultValue = "1000")
    int memoryMaxFacts;

    @ConfigProperty(name = "engine.memory.max-tier", defaultValue = "0")
    int memoryMaxTier;

    @ConfigProperty(name = "engine.memory.conflict-policy", defaultValue = "retire-on-conflict")
    String memoryConflictPolicy;

    @ConfigProperty(name = "engine.memory.in-memory-namespace")
    java.util.Optional<String> memoryInMemoryNamespace;

    @ConfigProperty(name = "engine.memory.injection-mode", defaultValue = "relevant")
    String memoryInjectionMode;

    @ConfigProperty(name = "engine.memory.retrieval", defaultValue = "top-k")
    String memoryRetrieval;

    @ConfigProperty(name = "engine.memory.inject-tags")
    java.util.Optional<String> memoryInjectTags;

    @ConfigProperty(name = "engine.memory.consolidate-interval-seconds", defaultValue = "0")
    long memoryConsolidateIntervalSeconds;

    @ConfigProperty(name = "engine.memory.retirement-retention-days", defaultValue = "90")
    long memoryRetirementRetentionDays;

    @ConfigProperty(name = "engine.memory.inject-top-k", defaultValue = "5")
    int memoryInjectTopK;

    @ConfigProperty(name = "engine.memory.inject-token-budget", defaultValue = "400")
    int memoryInjectTokenBudget;

    @ConfigProperty(name = "engine.memory.cache", defaultValue = "true")
    boolean memoryCacheEnabled;

    // Provenance (ext-02, optional)
    @ConfigProperty(name = "engine.provenance.enabled", defaultValue = "false")
    boolean provenanceEnabled;

    @ConfigProperty(name = "engine.provenance.backend", defaultValue = "auto")
    String provenanceBackend;

    // Data Policy (ext-02, optional)
    @ConfigProperty(name = "engine.datapolicy.enabled", defaultValue = "false")
    boolean dataPolicyEnabled;

    @ConfigProperty(name = "engine.datapolicy.rules", defaultValue = "")
    java.util.Optional<String> dataPolicyRules;

    @ConfigProperty(name = "engine.decision.prompt-relation.enabled", defaultValue = "false")
    boolean decisionPromptRelationEnabled;

    @ConfigProperty(name = "engine.decision.prompt-relation.threshold", defaultValue = "0.7")
    double decisionPromptRelationThreshold;

    /** Shared memory store instance (lazily created, used by tools and extension ports). */
    public boolean isMemoryEnabled() {
        return memoryEnabled;
    }

    public synchronized de.augmentia.oc.engine.core.port.store.MemoryStore memoryStore() {
        if (sharedMemoryStore == null) sharedMemoryStore = createMemoryStore();
        return sharedMemoryStore;
    }

    /** Hard-deletes memory data and lets host hooks purge linked artifacts. */
    public int purgeMemory(de.augmentia.oc.engine.core.model.MemoryScope scope) {
        de.augmentia.oc.engine.core.port.store.MemoryStore store = memoryStore();
        if (store == null) return 0;
        java.util.List<de.augmentia.oc.engine.core.model.Fact> facts = java.util.List.of();
        try {
            facts = store.query(new de.augmentia.oc.engine.core.model.MemoryQuery(
                    null, null, null, null, Integer.MAX_VALUE, scope, true));
        } catch (RuntimeException e) {
            LOG.warnf("cannot capture memory facts before purge: %s", e.getMessage());
        }
        int deleted = store.deleteAll(scope);
        de.augmentia.oc.engine.core.model.MemoryPurgeContext context =
                new de.augmentia.oc.engine.core.model.MemoryPurgeContext(scope, facts);
        try {
            de.augmentia.oc.engine.core.port.store.ProvenanceStore provenance =
                    qocEngine == null ? null : qocEngine.provenanceStore();
            new de.augmentia.oc.engine.runtime.memory.MemoryArtifactPurgeHook(
                    toolResultCache, toolOutput, provenance).purge(context);
        } catch (RuntimeException e) {
            LOG.warnf("built-in memory artifact purge failed: %s", e.getMessage());
        }
        if (memoryPurgeHooks != null) {
            for (de.augmentia.oc.engine.core.port.runtime.MemoryPurgeHook hook : memoryPurgeHooks) {
                try {
                    hook.purge(context);
                } catch (RuntimeException e) {
                    LOG.warnf("memory purge hook failed: %s", e.getMessage());
                }
            }
        }
        return deleted;
    }

    public de.augmentia.oc.engine.core.port.store.MemoryStore createMemoryStore() {
        if (!memoryEnabled) return null; // NoOpMemoryStore via ExtensionPorts default
        String backend = memoryBackend == null ? "auto" : memoryBackend.trim().toLowerCase();
        if ("auto".equals(backend)) {
            backend = memoryMode ? "memory" : "sql";
        }
        de.augmentia.oc.engine.core.model.MemoryConflictPolicy conflictPolicy;
        try {
            conflictPolicy = de.augmentia.oc.engine.core.model.MemoryConflictPolicy
                    .parse(memoryConflictPolicy);
        } catch (IllegalArgumentException e) {
            java.util.logging.Logger.getLogger(Engine.class.getName())
                    .warning("Invalid memory conflict policy; using retire-on-conflict: "
                            + e.getMessage());
            conflictPolicy = de.augmentia.oc.engine.core.model.MemoryConflictPolicy.RETIRE_ON_CONFLICT;
        }
        de.augmentia.oc.engine.core.port.store.MemoryStore store;
        if ("memory".equals(backend) || "inmemory".equals(backend)) {
            store = createInMemoryMemoryStore(conflictPolicy);
        } else if (dataSource == null) {
            java.util.logging.Logger.getLogger(Engine.class.getName())
                    .warning("Memory backend 'sql' requested but no dataSource; falling back to in-memory");
            store = createInMemoryMemoryStore(conflictPolicy);
        } else {
            try {
                if (memoryMode) {
                    store = createInMemoryMemoryStore(conflictPolicy);
                } else if (de.augmentia.oc.engine.adapter.sql.SqlBackend.isSqlite(dataSource)) {
                    store = new de.augmentia.oc.engine.adapter.sqlite.SqliteMemoryStore(
                            dataSource, conflictPolicy);
                } else {
                    store = new de.augmentia.oc.engine.adapter.sql.SqlMemoryStore(
                            dataSource, conflictPolicy);
                }
            } catch (RuntimeException e) {
                java.util.logging.Logger.getLogger(Engine.class.getName())
                        .warning("Memory store creation failed: " + e.getMessage());
                store = createInMemoryMemoryStore(conflictPolicy);
            }
        }
        if (metrics != null) {
            store = new de.augmentia.oc.engine.runtime.memory.MetricsMemoryStore(store, metrics);
        }
        if (memoryMaxFacts <= 0 && memoryMaxTier < 0) return store;
        return new de.augmentia.oc.engine.runtime.memory.BoundedMemoryStore(
                store, memoryMaxFacts, memoryMaxTier);
    }

    private de.augmentia.oc.engine.core.port.store.MemoryStore createInMemoryMemoryStore(
            de.augmentia.oc.engine.core.model.MemoryConflictPolicy conflictPolicy) {
        String namespace = memoryInMemoryNamespace == null ? ""
                : memoryInMemoryNamespace.orElse("").trim();
        if (namespace.isEmpty()) {
            return new de.augmentia.oc.engine.adapter.memory.InMemoryMemoryStore(conflictPolicy);
        }
        return new de.augmentia.oc.engine.adapter.memory.InMemoryMemoryStore(
                conflictPolicy,
                de.augmentia.oc.engine.adapter.memory.MemoryStoreState.shared(namespace));
    }

    public de.augmentia.oc.engine.core.port.store.ProvenanceStore createProvenanceStore() {
        if (!provenanceEnabled) return null; // NoOpProvenanceStore via ExtensionPorts default
        String backend = provenanceBackend == null ? "auto" : provenanceBackend.trim().toLowerCase();
        de.augmentia.oc.engine.core.port.store.ProvenanceStoreFactory factory = null;
        for (de.augmentia.oc.engine.core.port.store.ProvenanceStoreFactory candidate
                : de.augmentia.oc.engine.core.wiring.AddonLoader.load(
                        de.augmentia.oc.engine.core.port.store.ProvenanceStoreFactory.class)) {
            if (candidate != null && candidate.enabled()) {
                factory = candidate;
                break;
            }
        }
        if (factory == null) {
            java.util.logging.Logger.getLogger(Engine.class.getName())
                    .warning("Provenance addon not present; provenance disabled");
            return null;
        }
        try {
            return factory.create(backend, memoryMode, dataSource);
        } catch (RuntimeException e) {
            java.util.logging.Logger.getLogger(Engine.class.getName())
                    .warning("Provenance store creation failed: " + e.getMessage());
            return null;
        }
    }

    public de.augmentia.oc.engine.core.contract.permission.DataPolicy createDataPolicy() {
        if (!dataPolicyEnabled) return null; // NoOpDataPolicy via ExtensionPorts default
        String rulesPath = dataPolicyRules.orElse("");
        if (rulesPath.isBlank()) return de.augmentia.oc.engine.core.noop.NoOpDataPolicy.INSTANCE;
        try {
            return de.augmentia.oc.engine.core.eval.DataPolicyRules.load(java.nio.file.Path.of(rulesPath));
        } catch (RuntimeException e) {
            java.util.logging.Logger.getLogger(Engine.class.getName())
                    .warning("DataPolicy rules load failed: " + e.getMessage());
            return de.augmentia.oc.engine.core.noop.NoOpDataPolicy.INSTANCE;
        }
    }

    private de.augmentia.oc.engine.core.wiring.ExtensionPorts buildExtensionPorts() {
        de.augmentia.oc.engine.core.wiring.ExtensionPorts.Builder builder =
                new de.augmentia.oc.engine.core.wiring.ExtensionPorts.Builder();
        builder.provenance(createProvenanceStore());
        builder.memory(memoryStore());
        builder.decision(decisionEnabled
                ? new de.augmentia.oc.engine.runtime.provider.client.TypeSafeDecisionAdapter(
                        decisionBaseUrl, decisionModel,
                        decisionApiKey.orElse(null), decisionTimeoutSeconds, decisionMaxRetries)
                : new de.augmentia.oc.engine.core.noop.NoOpDecisionModel());
        builder.dataPolicy(createDataPolicy());
        builder.agentAuthoring(agentCatalogue == null ? null : new AgentCatalogueAuthoringPort(agentCatalogue));
        return builder.build();
    }

    @jakarta.inject.Inject
    jakarta.enterprise.inject.Instance<de.augmentia.oc.engine.http.port.ExtensionPortContributor> extensionPortContributors;

    @PostConstruct
    void wire() {
        InstanceMode mode = InstanceMode.parse(instanceMode);
        LOG.infof("Instance mode: %s", mode.name().toLowerCase(java.util.Locale.ROOT));
        effectiveAuthorizer = new SkillAuthorizer(toolAuthorizer == null ? ToolAuthorizer.defaultAuthorizer() : toolAuthorizer);
        // Bridge Quarkus config → system properties for CacheAffinity and FactoryData (engine module)
        System.setProperty("engine.cache.session-id-header", cacheSessionIdHeaderProperty);
        System.setProperty("engine.factory.data-dir", config.factoryDataDir());
        System.setProperty("engine.workflow.command-policy.enabled",
                String.valueOf(workflowCommandPolicyEnabled));
        System.setProperty("engine.factory.enabled", String.valueOf(factoryEnabled));
        if (workflowCommandAllowlist != null && workflowCommandAllowlist.isPresent()
                && !workflowCommandAllowlist.orElse("").isBlank()) {
            System.setProperty("engine.workflow.command-allowlist", workflowCommandAllowlist.orElse(""));
        }
        clock = new SystemClock();
        promptSlots = new java.util.concurrent.Semaphore(Math.max(1, maxConcurrentPrompts));
        helperLlmSlots = new java.util.concurrent.Semaphore(Math.max(1, helperLlmMaxConcurrent));

        // Startup guard: memory mode disables DB and recovery.
        memoryMode = "memory".equalsIgnoreCase(storageKind) || "file".equalsIgnoreCase(storageKind);
        if (memoryMode && recoveryEnabled) {
            throw new IllegalStateException("Recovery is not available in memory mode");
        }
        if (memoryMode) {
            // Do not resolve the datasource at all: Quarkus keeps an inactive
            // synthetic bean whose proxy would only fail on first use.
            dataSource = null;
            if ("file".equalsIgnoreCase(storageKind)) {
                LOG.info("Storage mode: file (runtime in-memory, workflows/agents from files; no recovery)");
            } else {
                LOG.info("Storage mode: memory (no database, no recovery)");
            }
        } else {
            dataSource = dataSourceInstance.get();
            if (!de.augmentia.oc.engine.adapter.sql.DbHealthSql.isHealthy(dataSource, 3)) {
                throw new IllegalStateException(
                        "Storage mode " + storageKind + " requires an active datasource");
            }
            LOG.info("Storage mode: " + dbKind);
        }
        de.augmentia.oc.engine.core.wiring.StorageKind kind;
        if (memoryMode) {
            kind = de.augmentia.oc.engine.core.wiring.StorageKind.MEMORY;
        } else if ("sqlite".equalsIgnoreCase(storageKind) || "sqlite".equalsIgnoreCase(dbKind)) {
            kind = de.augmentia.oc.engine.core.wiring.StorageKind.SQLITE;
        } else {
            kind = de.augmentia.oc.engine.core.wiring.StorageKind.POSTGRES;
        }
        if (kind == de.augmentia.oc.engine.core.wiring.StorageKind.SQLITE) Sqlite.enableWal(dataSource);

        // Shared RuntimeState for in-memory adapters (null for DB backends).
        // Minimal mode: only direct-execution state is kept; optional stores are no-ops.
        de.augmentia.oc.engine.adapter.memory.RuntimeState memoryState = null;
        if (kind == de.augmentia.oc.engine.core.wiring.StorageKind.MEMORY) {
            memoryState = new de.augmentia.oc.engine.adapter.memory.RuntimeState();
        }

        de.augmentia.oc.engine.core.wiring.StorageConfig storageConfig =
                new de.augmentia.oc.engine.core.wiring.StorageConfig(kind);
        de.augmentia.oc.engine.core.wiring.Stores stores =
                de.augmentia.oc.engine.adapter.StorageFactory.create(
                        storageConfig, memoryState, dataSource, clock, null);

        journal = stores.journal();
        storesField = stores;
        storageConfigField = storageConfig;
        conversation = stores.conversation();
        sessions = (SessionStore) stores.sessions();
        sessionWorkspaces = sessions instanceof de.augmentia.oc.engine.core.port.store.SessionWorkspaceStore
                ? (de.augmentia.oc.engine.core.port.store.SessionWorkspaceStore) sessions : null;
        storageSnapshots = stores.snapshots();
        toolResultCache = stores.toolCache();
        instanceId = java.util.UUID.randomUUID().toString();
        ClaimStore claims = stores.claims();
        ApprovalStore approvals = stores.approvals();
        instructions = stores.instructions();
        toolOutput = stores.toolOutputs();
        credentialStore = stores.credentials();
        // SessionWake is intentionally a no-op: background subagent results are
        // retrieved explicitly via subagent(sessionID=...) or the task registry.
        // Auto-resume via a synthetic prompt is not implemented (H12).
        SessionWake wake = session -> LOG.debugf("SessionWake: no-op for %s", session.value());

        sessionService = new SessionService(journal, sessions, conversation, clock, wake,
                sessions::removeInbox);
        sessionTreeService = new SessionTreeService(conversation, journal, sessions, sessionService,
                clock, toolOutput, running::containsKey, this::resolveAgent,
                () -> Path.of(config.workspace()));
        sessionRetention = new SessionRetention(sessions, journal, clock, sessionRetentionDays);
        ApprovalStore permissionApprovals = stores.approvals();
        de.augmentia.oc.engine.core.port.human.ApprovalSource effectiveApproval =
                asyncApprovalEnabled && durableApprovalSource != null
                        ? durableApprovalSource : approvalSource;
        de.augmentia.oc.engine.core.contract.permission.AskMode askMode =
                parseAskMode(permissionAskMode);
        permissionEngine = new PermissionEngine(Option.some(permissionApprovals),
                Option.some(effectiveApproval), Option.some((PolicySource) () -> List.of()), Option.none(), askMode);
        if (approvalSource != null) {
            int orphaned = approvalSource.recoverOrphans();
            if (orphaned > 0) {
                LOG.warnf("recovered %d orphaned approval request(s)", orphaned);
            }
        }

        workspacePath = Path.of(config.workspace()).toAbsolutePath().normalize();
        try {
            workspacePath = workspacePath.toRealPath();
        } catch (java.io.IOException ignored) {
            // Keep the logical path when the workspace does not exist yet.
        }
        workspaceBase = workspacePath;
        buildWorkspaceRuntime();
        workspaceFileService = new WorkspaceFileService(workspaceBase, this::workspaceRoot, fileSystem);
    }


    private void buildWorkspaceRuntime() {
commandLoader = new CommandLoader(workspacePath,
                Path.of(System.getProperty("user.home", "."), ".config", "opencode"));
        NioFileSystem nio = new NioFileSystem(workspacePath);
        fileSystem = new CachedFileSystem(nio);
        FileSystem fs = fileSystem;
        snapshots = memoryMode
                ? storageSnapshots
                : ("sqlite".equalsIgnoreCase(dbKind)
                        ? new SqliteSnapshots(dataSource, fs)
                        : new SqlSnapshots(dataSource, fs));
        revert = new Revert(journal, Option.some(snapshots), Option.some(instructions));
        // workspaceBase stays at the root workspace set in wire(); it must not
        // follow workspace switches, otherwise allowedBaseFor nests per user.
        FileAccess access = new FileAccess(fs, workspacePath, workspacePath);
        permissionGate = request -> {
            SessionInfo info = sessions.info(request.sessionId()).orElse(null);
            List<Rule> sessionRules = info == null ? List.of() : info.permissions();
            Option<AgentId> agent = info == null ? Option.none() : Option.some(info.agent());
            List<Rule> agentRules = List.of(new Rule("*", "*", Effect.ALLOW), new Rule("grep", "*", Effect.ASK));
            if (info != null) {
                try {
                    String agentName = agentCatalogue.nameOf(info.agent());
                    EngineConfig.AgentConfig cfg = agentCatalogue.config(agentName);
                    // Same rule set as the context builder: global defaults first,
                    // then agent-specific rules (last match wins). Without this,
                    // ENGINE_PERMISSION_DEFAULT is dead as soon as an agent declares
                    // any permission, and unlisted actions (e.g. read) fall through
                    // to NO_MATCH_EFFECT=ASK.
                    agentRules = agentProfile(info.agent(), agentName, cfg).permissions();
                } catch (RuntimeException e) {
                    LOG.warnf("cannot resolve agent rules for %s: %s", info.agent(), e.getMessage());
                }
            }
            LOG.debugf("permission check session=%s action=%s", request.sessionId().value(), request.action());
            Span pspan = tracer().spanBuilder("permission.assert")
                    .setAttribute("session.id", request.sessionId().value())
                    .setAttribute("action", request.action())
                    .startSpan();
            try (Scope pscope = pspan.makeCurrent()) {
            java.util.List<de.augmentia.oc.engine.core.model.SavedApproval> savedApprovals =
                    info == null ? java.util.List.of() : storesField.approvals().list(info.projectId());
            PermissionCheck check = new PermissionCheck(request, agent, agentRules, sessionRules,
                    savedApprovals, List.of());
            // HITL is always asynchronous: the prompt thread never waits for a
            // human decision. The approval source persists the request and the
            // run resumes when PermissionResource/HttpApi receives the reply.
            permissionEngine.assertAllowedAsync(check);
            pspan.setAttribute("result", "checked");
            pspan.end();
            }
        };
        registry = new ToolRegistry();
        registry.register(ReadTool.definition(fs, access, permissionGate, toolOutput));
        registry.register(WriteTool.definition(fs, access, permissionGate));
        registry.register(EditTool.definition(fs, access, permissionGate));
        registry.register(DeleteTool.definition(fs, access, permissionGate));
        registry.register(PatchTool.definition(fs, access, permissionGate));
        registry.register(GlobTool.definition(fs, access, permissionGate));
        registry.register(GrepTool.definition(fs, access, permissionGate, toolOutput));
        ProcessRunner processRunner = createProcessRunner(workspacePath);
        System.setProperty("engine.background.events.enabled", String.valueOf(backgroundEventsEnabled));
        System.setProperty("engine.background.wait-max-seconds", String.valueOf(backgroundWaitMaxSeconds));
        processRegistry = new ProcessRegistry(
                snapshot -> publishShellLifecycle(snapshot, true),
                snapshot -> publishShellLifecycle(snapshot, false));
        registry.register(ShellTool.definition(processRunner, workspacePath, workspacePath, null,
                permissionGate, processRegistry));
        registry.register(ProcessTool.definition(processRegistry));
        subagentTool = new SubagentTool(null, permissionGate);
        registry.register(SubagentTool.definition(subagentTool));
        registry.register(TaskTool.definition(subagentTool));
        // Memory tools (ext-03, optional, gated by engine.memory.enabled)
        // Quarkus-side addon tools are contributed by CDI beans.
        QuarkusToolContext quarkusToolContext = new QuarkusToolContext(
                this, permissionGate, workspacePath, processRunner, fs);
        addonRegistry.registerTools(registry, quarkusToolContext);
        // Web and worktree tools are now contributed by WebToolContributor
        // and WorktreeToolContributor (CDI beans, build-time gated).
        // Email tools are contributed by EmailToolContributor (build-time gated).
        todoTool = new TodoTool();
        registry.register(TodoTool.definition(todoTool));
        int qMaxRetries = questionAutoRetry ? questionMaxRetries : 0;
        long qTimeout = questionTimeoutSeconds;
        allowAll = List.of(new Rule("*", "*", Effect.ALLOW));
        // Wire DataSource for DB-backed MCP server persistence (postgres/sqlite).
        McpServerPersistence.setDataSource(dataSource);
        mcp = new McpRegistry(registry, new JdkHttpTransport(), processRunner,
                Option.some(credentialStore));
        mcp.setup(registry, config, a2aConfig);

        // Saga/undo support: discovered via ServiceLoader so the core engine and
        // native-core profile carry no undo implementation classes.
        undoSupport = discoverUndoSupport();
        if (undoSupport != null) {
            undoSupport.initialize(registry, conversation, journal, toolRuntimeRef::get, clock);
        }

        toolSnapshot = registry.snapshot(allowAll);
        toolRuntime = new ToolRuntime(toolSnapshot, effectiveAuthorizer,
                permissionGate, toolHooks, toolOutput, toolResultCache, stepTimeoutSeconds);
        toolRuntimeRef.set(toolRuntime);
        instructionLoader = instructionsEnabled
                ? new NioInstructionLoader(
                        Path.of(System.getProperty("user.home", "."),
                                ".config", "opencode"),
                        instructionsLoadGlobal,
                        instructionsLoadAncestors,
                        instructionsMaxBytes)
                : InstructionLoader.none();
        contextBuilder = new ContextBuilder(conversation, skillCatalog, instructionLoader,
                instructions == null ? Option.none() : Option.some(instructions), config.skillFilter(),
                ContextBuilder.defaults(permissionDefault, permissionDefaultsFile()));
        LOG.infof("context builder skill(s): %d", contextBuilder.skillCount());
        if (contextBuilder != null && qocEngine != null) contextBuilder.setDecisionModel(qocEngine.decisionModel());
        if (contextBuilder != null && memoryStore() != null) contextBuilder.setMemoryStore(memoryStore());
        if (contextBuilder != null) {
            contextBuilder.setMemoryEmbeddingProvider(memoryEmbeddingProvider);
            contextBuilder.setMemoryInjectionMode(memoryInjectionMode);
            contextBuilder.setMemoryRetrieval(memoryRetrieval);
            contextBuilder.setMemoryTags(splitCsv(memoryInjectTags == null ? "" : memoryInjectTags.orElse("")));
            contextBuilder.setMemoryInjectTopK(memoryInjectTopK);
            contextBuilder.setMemoryInjectTokenBudget(memoryInjectTokenBudget);
            contextBuilder.setMemoryCacheEnabled(memoryCacheEnabled);
        }

        // Create QocEngine (BaseEngine) for workflow delegation
        // Use Quarkus's stores for QocEngine (shared data)
        de.augmentia.oc.engine.runtime.QocEngine.EngineConfig qocConfig =
                new de.augmentia.oc.engine.runtime.QocEngine.EngineConfig(
                        retryDelay1Seconds, retryDelay2Seconds, retryMaxAttempts,
                        preflightEnabled, preflightTtlSeconds, preflightTimeoutSeconds,
                        preflightDnsEnabled, preflightHttpCheckEnabled,
                        loopDetectionThreshold, triageEnabled, triageMaxAttempts,
                        webhookEnabled, webhookUrl, webhookFormat,
                        stepTimeoutSeconds, Math.max(1, maxTurnToolCalls), Math.max(0, maxTurnTokens),
                        Math.max(1, maxTurnWallMinutes),
                        modelContextLimit, compactionThreshold);
        qocEngine = de.augmentia.oc.engine.runtime.QocEngine.create(
                storesField, storageConfigField, clock, recoveryEnabled,
                provider,
                qocConfig,
                new QuarkusEventPublisher(eventBus),
                new de.augmentia.oc.engine.runtime.callback.AgentResolver() {
                    public String nameOf(de.augmentia.oc.engine.core.model.AgentId agent) {
                        String n = agentCatalogue.nameOf(agent);
                        if (n != null) return n;
                        if (agent != null && agent.value() != null && agent.value().startsWith("wf:")) {
                            return agent.value().substring(3);
                        }
                        return agent == null ? null : agent.value();
                    }
                    public de.augmentia.oc.engine.runtime.QocEngine.AgentConfig config(String name) {
                        String lookup = name;
                        if (lookup != null && lookup.startsWith("wf:")) {
                            lookup = lookup.substring(3);
                        }
                        // 1. QOC catalogue (config / Markdown agents).
                        EngineConfig.AgentConfig cfg = agentCatalogue.config(lookup);
                        if (cfg != null) {
                            java.util.List<String> tools = (cfg.toolAllow() == null || cfg.toolAllow().contains("*"))
                                    ? java.util.List.of() : java.util.List.copyOf(cfg.toolAllow());
                            return new de.augmentia.oc.engine.runtime.QocEngine.AgentConfig(
                                    name, cfg.model(), 0.3, 4096, 1.0,
                                    cfg.system() == null ? "" : cfg.system(),
                                    tools,
                                    java.util.List.of(), java.util.List.of(), java.util.List.of(), false,
                                    de.augmentia.oc.engine.core.model.Option.none());
                        }
                        // 2. Workflow agent store (DB) -- workflow-managed agents.
                        try {
                            if (workflowAgentProviderInstance != null && workflowAgentProviderInstance.isResolvable()) {
                                de.augmentia.oc.engine.http.spi.WorkflowAgentView a =
                                        workflowAgentProviderInstance.get().find(lookup);
                                if (a != null) {
                                        java.util.List<String> tools = a.tools() == null ? java.util.List.of() : a.tools();
                                        de.augmentia.oc.engine.core.model.Option<de.augmentia.oc.engine.core.json.Schema> schemaOpt =
                                                de.augmentia.oc.engine.core.model.Option.none();
                                        if (a.responseSchema() != null && !a.responseSchema().isEmpty()) {
                                            try {
                                                de.augmentia.oc.engine.core.json.Result<de.augmentia.oc.engine.core.json.Schema> parsed =
                                                        de.augmentia.oc.engine.core.json.JsonSchema.parse(
                                                                de.augmentia.oc.engine.core.json.JsonValues.fromJava(a.responseSchema()));
                                                if (parsed instanceof de.augmentia.oc.engine.core.json.Result.Ok<de.augmentia.oc.engine.core.json.Schema> ok) {
                                                    schemaOpt = de.augmentia.oc.engine.core.model.Option.some(ok.value());
                                                }
                                            } catch (RuntimeException ignored) {}
                                        }
                                        return new de.augmentia.oc.engine.runtime.QocEngine.AgentConfig(
                                                name,
                                                a.model() == null || a.model().isBlank() ? null : a.model(),
                                                a.temperature(),
                                                a.maxTokens() > 0 ? a.maxTokens() : 4096,
                                                a.topP() > 0 ? a.topP() : 1.0,
                                                a.systemPrompt() == null ? "" : a.systemPrompt(),
                                                tools == null ? java.util.List.of() : tools,
                                                a.guardrailsInput() == null ? java.util.List.of() : a.guardrailsInput(),
                                                a.guardrailsOutput() == null ? java.util.List.of() : a.guardrailsOutput(),
                                                a.hooks() == null ? java.util.List.of() : a.hooks(),
                                                a.jsonOutput(),
                                                schemaOpt,
                                                java.util.List.of(),
                                                a.dataPolicyRules() == null ? "" : a.dataPolicyRules(),
                                                a.permissions() == null ? java.util.List.of() : a.permissions());
                                }
                            }
                        } catch (RuntimeException ignored) {}
                        return null;
                    }
                },
                new de.augmentia.oc.engine.runtime.callback.TracerProvider() {
                    public Object startSpan(String name, java.util.Map<String, String> attributes) {
                        return tracer().spanBuilder(name).startSpan();
                    }
                    public void endSpan(Object span) {
                        if (span instanceof io.opentelemetry.api.trace.Span s) s.end();
                    }
                },
                new de.augmentia.oc.engine.core.wiring.ToolDependencies(
                        fileSystem,
                        new de.augmentia.oc.engine.adapter.process.JdkProcessRunner(),
                        new de.augmentia.oc.engine.adapter.net.JdkHttpTransport(),
                        workspacePath,
                        sink -> {
                            // Register MCP tools into QocEngine's ToolRegistry
                            try {
                                de.augmentia.oc.engine.runtime.tool.mcp.McpServerManager mgr = mcp.manager();
                                for (String serverName : mgr.serverNames()) {
                                    if (mgr.status(serverName) != de.augmentia.oc.engine.runtime.tool.mcp.McpServerStatus.CONNECTED) continue;
                                    de.augmentia.oc.engine.runtime.tool.mcp.McpClient client = mgr.client(serverName);
                                    if (client == null) continue;
                                    for (de.augmentia.oc.engine.runtime.tool.mcp.McpRegistrar.McpToolSpec tool : mgr.discovered(serverName)) {
                                        sink.accept(de.augmentia.oc.engine.runtime.tool.mcp.McpTool.definition(
                                                serverName, tool.name(), tool.description(), tool.inputSchema(), client));
                                    }
                                }
                            } catch (RuntimeException e) {
                                LOG.warnf("MCP tool registration for QocEngine failed: %s", e.getMessage());
                            }
                        }),
                buildExtensionPorts(),
                // The host registry is authoritative in Quarkus: all tools are
                // contributed through QuarkusAddonRegistry. Passing an empty
                // list avoids a second ServiceLoader registration of the same
                // addon tools inside QocEngine.
                java.util.List.of(),
                contextBuilder);
        // QocEngine builds its own tool snapshot for the workflow path. The
        // host registry is the authoritative one (skills, MCP, addons), so the
        // workflow nodes must see exactly this snapshot and context builder.
        qocEngine.setGlobalToolSnapshot(toolSnapshot);
        qocEngine.setContextBuilder(contextBuilder);
        qocEngine.setMetrics(metrics);
        qocEngine.setHumanTasks(humanTaskStore());
        java.util.List<de.augmentia.oc.engine.core.port.human.HitlChannel> hitlChannels =
                new java.util.ArrayList<>();
        hitlChannels.add(new de.augmentia.oc.engine.runtime.hitl.LoggingHitlChannel());
        if (emailHitlChannel != null && emailHitlChannel.isConfigured()) {
            hitlChannels.add(emailHitlChannel);
        }
        qocEngine.setHitlChannels(new de.augmentia.oc.engine.runtime.hitl.HitlChannels(hitlChannels));
        qocEngine.setContextBuilderForWorkspaceFactory(workspace -> {
            java.nio.file.Path ws = workspace.toAbsolutePath().normalize();
            de.augmentia.oc.engine.adapter.fs.NioInstructionLoader instructionLoader =
                    new de.augmentia.oc.engine.adapter.fs.NioInstructionLoader(
                            java.nio.file.Path.of(System.getProperty("user.home", "."),
                                    ".config", "opencode"),
                            Boolean.parseBoolean(System.getProperty("ENGINE_INSTRUCTIONS_LOAD_GLOBAL", "false")),
                            Boolean.parseBoolean(System.getProperty("ENGINE_INSTRUCTIONS_LOAD_ANCESTORS", "true")),
                            32768);
            de.augmentia.oc.engine.runtime.skill.SkillCatalog skillCatalog =
                    de.augmentia.oc.engine.runtime.skill.SkillCatalog.empty();
            if (skillsEnabledProperty) {
                java.util.List<java.nio.file.Path> skillRoots =
                        de.augmentia.oc.engine.runtime.skill.SkillRoots.resolve(
                                ws, skillsWorkspaceOnly, skillsLoadWorkspace,
                                skillsLoadGlobal, skillsLoadQocConfig,
                                qocConfigDirProperty.orElse(""), config.skillPaths(),
                                skillsRootsProperty.orElse(""));
                if (!skillRoots.isEmpty()) {
                    try {
                        skillCatalog = de.augmentia.oc.engine.runtime.skill.SkillCatalog.of(
                                new de.augmentia.oc.engine.runtime.skill.SkillScanner(
                                        new de.augmentia.oc.engine.adapter.fs.NioFileSystem(ws))
                                        .loadRoots(skillRoots, new de.augmentia.oc.engine.runtime.skill.SkillParser()),
                                config.skillAllow(), config.skillDeny(), config.skillMax());
                    } catch (RuntimeException ignored) {
                        skillCatalog = de.augmentia.oc.engine.runtime.skill.SkillCatalog.empty();
                    }
                }
            }
            de.augmentia.oc.engine.runtime.context.ContextBuilder cb = new de.augmentia.oc.engine.runtime.context.ContextBuilder(
                    storesField.conversation(), skillCatalog, instructionLoader,
                    de.augmentia.oc.engine.core.model.Option.none(),
                    de.augmentia.oc.engine.runtime.skill.SkillFilterOptions.defaults(),
                    de.augmentia.oc.engine.runtime.context.ContextBuilder.leastPrivilegeDefaults());
            cb.setDecisionModel(qocEngine.decisionModel());
            cb.setMemoryEmbeddingProvider(memoryEmbeddingProvider);
            if (qocEngine.memoryStore() != null
                    && qocEngine.memoryStore() != de.augmentia.oc.engine.core.noop.NoOpMemoryStore.INSTANCE) {
                cb.setMemoryStore(qocEngine.memoryStore());
            }
            return cb;
        });
        // Workflow agent sessions must see the run workspace, not the host's
        // global workspace. QocEngine uses this factory for node-local tool
        // snapshots (file/shell tools and process CWD).
        qocEngine.setToolSnapshotFactory(this::buildEphemeralBaseSnapshot);
        if (toolTokenEnabled && toolTokenSigningKey != null && !toolTokenSigningKey.isBlank()
                && !"disabled".equalsIgnoreCase(toolTokenSigningKey)) {
            qocEngine.toolTokenService = new de.augmentia.oc.engine.adapter.security.HmacToolTokenService(toolTokenSigningKey);
        }
        qocEngine.setWorkflowMaxSteps(workflowMaxSteps);
        qocEngine.setWorkflowNodeMaxRepetitions(workflowNodeMaxRepetitions);
        // Interactive turn boundary: route the "continue?" question through
        // the same durable question tool the agent itself uses, so the answer
        // can arrive via web UI or email reply.
        qocEngine.setQuestionAsker((sessionId, questionText) -> {
            de.augmentia.oc.engine.core.port.human.QuestionSource.Question question =
                    new de.augmentia.oc.engine.core.port.human.QuestionSource.Question(
                            "Step limit reached",
                            questionText,
                            java.util.List.of(
                                    new de.augmentia.oc.engine.core.port.human.QuestionSource.Option(
                                            "Yes", "Agent continues with further steps"),
                                    new de.augmentia.oc.engine.core.port.human.QuestionSource.Option(
                                            "No", "Turn ends with a closing message")),
                            false);
            try {
                de.augmentia.oc.engine.core.port.human.QuestionSource.Answer answer =
                        questionSource.ask(sessionId, java.util.List.of(question));
                String picked = answer.selected().stream().findFirst().orElse("").trim();
                return picked.equalsIgnoreCase("ja") || picked.equalsIgnoreCase("yes");
            } catch (RuntimeException e) {
                LOG.debugf("continue-question failed: %s", e.getMessage());
                return false;
            }
        });
        qocEngine.setPreflightContext(new de.augmentia.oc.engine.runtime.resilience.PreflightChecker.PreflightContext(
                config == null ? null : config.url(),
                providerApiKey,
                () -> memoryMode || de.augmentia.oc.engine.adapter.sql.DbHealthSql.isHealthy(dataSource, 3),
                workspacePath));
        // Resilience components
        preflightChecker = new de.augmentia.oc.engine.runtime.resilience.DefaultPreflightChecker(
                java.net.http.HttpClient.newBuilder()
                        .connectTimeout(java.time.Duration.ofSeconds(Math.max(1, preflightTimeoutSeconds)))
                        .build(),
                java.time.Duration.ofSeconds(Math.max(1, preflightTimeoutSeconds)),
                java.time.Duration.ofSeconds(Math.max(0, preflightTtlSeconds)),
                preflightDnsEnabled,
                preflightHttpCheckEnabled);
        errorClassifier = new de.augmentia.oc.engine.runtime.resilience.DefaultErrorClassifier(loopDetectionThreshold);
        retryPolicy = new de.augmentia.oc.engine.runtime.resilience.RetryPolicy.Default();
        de.augmentia.oc.engine.runtime.resilience.LoopDetector baseLoopDetector =
                new de.augmentia.oc.engine.runtime.resilience.LoopDetector.Default();
        de.augmentia.oc.engine.runtime.resilience.TriageService baseTriageService =
                triageEnabled
                        ? new de.augmentia.oc.engine.runtime.resilience.LlmTriageService(provider, modelRef)
                        : new de.augmentia.oc.engine.runtime.resilience.NoOpTriageService();
        de.augmentia.oc.engine.runtime.resilience.DecisionSupport decisionSupport =
                discoverDecisionSupport();
        if (decisionSupport != null) {
            loopDetector = decisionSupport.wrapLoop(baseLoopDetector, qocEngine.decisionModel());
            triageService = decisionSupport.wrapTriage(baseTriageService, qocEngine.decisionModel());
        } else {
            loopDetector = baseLoopDetector;
            triageService = baseTriageService;
        }
        if (permissionEngine != null) permissionEngine.setDecisionModel(qocEngine.decisionModel());
        webhookAlerter = new de.augmentia.oc.engine.runtime.resilience.WebhookAlerter.Default(webhookUrl, webhookFormat);
        modelRef = new ModelRef(ProviderId.create(), ModelId.create());
        titleGenerator = new TitleGenerator(provider, modelRef);
        step = new Step(provider, toolRuntime);
        qocEngine.setStep(step);
        if (subagentTool != null) {
            subagentTool.setRunner((parent, agentName, prompt, depth, principal) ->
                    runSubagent(parent, agentName, prompt, depth, principal));
        }
        // Crash recovery: resume sessions that were interrupted by a previous
        // process stop. Run after the execution components are wired so the
        // subagent runner exists. Full Quarkus tool parity for recovered
        // sessions is part of the recovery-overrides follow-up.
        if (!memoryMode && recoveryEnabled) {
            try {
                qocEngine.recover();
                LOG.info("Crash recovery completed");
            } catch (RuntimeException e) {
                LOG.warn("Crash recovery failed: " + e.getMessage(), e);
            }
        }
        compaction = new CompactionService(journal, conversation, instructions,
                new Compaction(journal, provider), clock, 8, provider);
        retentionService = new RetentionService(sessionRetention, sessions, journal, conversation, clock,
                (int) sessionRetentionDays, (int) auditRetentionDays, sessionWorkspaces, processRegistry,
                sessionRoles, running, instanceId, dataSource, toolResultCache, approvalSource,
                durableApprovalSource);
        retentionService.start();
        startMemoryMaintenance();
        startProjectionMonitor();
    }

    private void startProjectionMonitor() {
        if (!projectionMonitorEnabled && !projectionStartupCheckEnabled) return;
        projectionDriftMonitor = new ProjectionDriftMonitor(
                projectionMonitorLimit,
                projectionMonitorEnabled ? projectionMonitorAutoRebuild : projectionStartupAutoRebuild,
                this::scanProjectionDrift,
                sessionId -> rebuildConversationProjection(SessionId.parse(sessionId)),
                sessionId -> {
                    try {
                        return running.containsKey(SessionId.parse(sessionId));
                    } catch (IllegalArgumentException e) {
                        return false;
                    }
                });
        if (projectionMonitorEnabled) {
            projectionDriftMonitor.start(projectionMonitorIntervalSeconds,
                    projectionMonitorStartupDelaySeconds);
            LOG.infof("projection drift monitor enabled (interval=%ds, startupDelay=%ds, limit=%d, autoRebuild=%s)",
                    projectionMonitorIntervalSeconds, projectionMonitorStartupDelaySeconds,
                    projectionMonitorLimit, projectionMonitorAutoRebuild);
        } else {
            projectionDriftMonitor.runOnceAfter(projectionMonitorStartupDelaySeconds);
            LOG.infof("projection startup check enabled (startupDelay=%ds, limit=%d, autoRebuild=%s)",
                    projectionMonitorStartupDelaySeconds, projectionMonitorLimit,
                    projectionStartupAutoRebuild);
        }
    }

    private void startMemoryMaintenance() {
        if (!memoryEnabled || memoryConsolidateIntervalSeconds <= 0) return;
        memoryMaintenance = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "qoc-memory-maintenance");
            thread.setDaemon(true);
            return thread;
        });
        memoryMaintenance.scheduleWithFixedDelay(this::runMemoryMaintenance,
                memoryConsolidateIntervalSeconds, memoryConsolidateIntervalSeconds, TimeUnit.SECONDS);
    }

    private void runMemoryMaintenance() {
        try {
            de.augmentia.oc.engine.core.port.store.MemoryStore store = memoryStore();
            if (store == null) return;
            java.time.Instant cutoff = Instant.now().minus(
                    java.time.Duration.ofDays(Math.max(1, memoryRetirementRetentionDays)));
            for (de.augmentia.oc.engine.core.model.MemoryScope scope : store.scopes()) {
                de.augmentia.oc.engine.runtime.memory.MemoryConsolidator.consolidate(store, scope);
                store.purgeRetirementsBefore(cutoff, scope);
            }
        } catch (RuntimeException e) {
            LOG.warnf("memory maintenance failed: %s", e.getMessage());
        }
    }

    @PreDestroy
    void shutdownRetention() {
        if (retentionService != null) retentionService.shutdown();
        if (memoryMaintenance != null) memoryMaintenance.shutdownNow();
        if (projectionDriftMonitor != null) projectionDriftMonitor.close();
        if (processRegistry != null) processRegistry.closeAll();
        if (subagentTool != null) subagentTool.close();
    }

    public boolean deleteSession(SessionId id) {
        if (id == null) return false;
        if (running.containsKey(id)) {
            throw new IllegalStateException("session is currently running");
        }
        if (processRegistry != null) processRegistry.closeSession(id);
        if (subagentTool != null) subagentTool.closeSession(id);
        if (toolResultCache != null) {
            try { toolResultCache.deleteBySession(id.value()); } catch (RuntimeException e) { LOG.debugf("ignored: %s", e.getMessage()); }
        }
        if (toolOutput != null) {
            try { toolOutput.deleteBySession(id); } catch (RuntimeException e) { LOG.debugf("ignored: %s", e.getMessage()); }
        }
        try {
            var provenance = qocEngine == null ? null : qocEngine.provenanceStore();
            if (provenance != null) provenance.deleteBySession(id);
        } catch (RuntimeException e) { LOG.debugf("ignored: %s", e.getMessage()); }
        if (questionSource != null) {
            try { questionSource.deleteBySession(id.value()); }
            catch (RuntimeException e) { LOG.debugf("ignored: %s", e.getMessage()); }
        }
        if (approvalSource != null) {
            try { approvalSource.deleteBySession(id.value()); }
            catch (RuntimeException e) { LOG.debugf("ignored: %s", e.getMessage()); }
        }
        if (durableApprovalSource != null) {
            try { durableApprovalSource.deleteBySession(id.value()); }
            catch (RuntimeException e) { LOG.debugf("ignored: %s", e.getMessage()); }
        }
        try { humanTaskStore().deleteBySession(id.value()); }
        catch (RuntimeException e) { LOG.debugf("ignored: %s", e.getMessage()); }
        try { snapshotService().deleteSession(id); }
        catch (RuntimeException e) { LOG.debugf("ignored: %s", e.getMessage()); }
        boolean deleted = sessionRetention.delete(id);
        sessionRoles.remove(id);
        subagentRegistry.remove(id);
        return deleted;
    }

    public SessionId createSession() {
        return createSession(null, null);
    }

    public SessionId createSession(String agentName) {
        return createSession(agentName, null, "workspace");
    }

    public SessionId createSession(String agentName, String user) {
        return createSession(agentName, user, "workspace");
    }

    public SessionId createSession(String agentName, String user, String mode) {
        return createSession(agentName, user, mode, false);
    }

    public SessionId createSession(String agentName, String user, String mode, boolean retain) {
        return createSession(agentName, user, mode, retain, List.of("*"));
    }

    public SessionId createSession(String agentName, String user, String mode, boolean retain,
                                   List<String> roles) {
        String normalizedUser = (user == null || user.isBlank()) ? "anonymous" : user.trim();
        String normalizedMode = (mode == null || mode.isBlank()) ? "workspace" : mode.trim().toLowerCase();
        // Session-specific (ephemeral) workspaces are only created in serverless mode.
        // In server mode, ephemeral requests fall back to the regular workspace directory.
        if ("ephemeral".equals(normalizedMode) && !isServerlessMode()) {
            normalizedMode = "workspace";
        }
        // Use the fixed workspace base (not the mutable config.workspace()) so that
        // user-specific directories are always relative to the original base,
        // regardless of previous workspace switches.
        Path base = (workspacePath != null ? workspacePath : Path.of(config.workspace())).toAbsolutePath().normalize();
        Path directory = base;
        if (!"opencode".equalsIgnoreCase(normalizedUser) && !"anonymous".equalsIgnoreCase(normalizedUser)
                && !"local".equalsIgnoreCase(normalizedUser)) {
            Path candidate = base.resolve("user-ws").resolve(normalizedUser).normalize();
            if (candidate.startsWith(base)) {
                if (!java.nio.file.Files.isDirectory(candidate)) {
                    try {
                        java.nio.file.Files.createDirectories(candidate);
                    } catch (java.io.IOException ignored) {
                    }
                }
                if (java.nio.file.Files.isDirectory(candidate)) {
                    directory = candidate;
                }
            }
        }
        Location location = new Location(directory, projectIdFor(directory), Option.none());
        AgentId selected = resolveAgent(agentName);
        if (selected == null && (agentName == null || agentName.isBlank())
                && "guest".equalsIgnoreCase(normalizedUser)) {
            selected = resolveAgent("guest-reviewer");
        }
        AgentId agent = selected == null ? agentCatalogue.primaryId() : selected;
        Instant now = clock.now();
        SessionId id = sessionService.create(location, agent, Option.none(), now);
        String aName = agentCatalogue.nameOf(agent);
        if (aName == null || aName.isBlank()) aName = "session";
        // Title: Name + HHMMSS + SessionId (for logical caller identification)
        java.time.format.DateTimeFormatter fmt = java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")
                .withZone(java.time.ZoneId.systemDefault());
        String ts = fmt.format(now);
        String title = aName + " " + ts;
        sessions.put(new SessionInfo(id, location.projectId(), location, title, agent,
                Option.none(), List.of(), Money.zero(), TokenCount.zero(), now, now,
                Option.none(), Option.none(), 0, Option.none(), normalizedUser));
        if (sessionWorkspaces != null) {
            String root = directory.toString();
            if ("ephemeral".equals(normalizedMode)) {
                Path tempRoot = Path.of(config.sessionTempDir());
                if (!tempRoot.isAbsolute()) tempRoot = base.resolve(tempRoot);
                // Session-specific workspace named directly after the session ID.
                Path sessionDir = tempRoot.toAbsolutePath().normalize().resolve(id.value());
                try {
                    java.nio.file.Files.createDirectories(sessionDir);
                } catch (java.io.IOException e) {
                    throw new IllegalStateException("cannot create ephemeral session directory: " + sessionDir, e);
                }
                root = sessionDir.toString();
                sessionWorkspaces.put(id, "ephemeral", "active", root, instanceId, retain);
            } else {
                sessionWorkspaces.put(id, "workspace", "active", root, instanceId, retain);
            }
        }
        sessionRoles.put(id, roles == null ? List.of() : List.copyOf(roles));
        return id;
    }

    private AgentId resolveAgent(String selector) {
        if (selector == null || selector.isBlank()) return null;
        return agentCatalogue.list().stream()
                .filter(agent -> agent.name().equalsIgnoreCase(selector)
                        || agent.id().equalsIgnoreCase(selector))
                .findFirst()
                .map(AgentCatalogue.AgentDto::id)
                .map(AgentId::parse)
                .orElse(null);
    }

    /**
     * Switches the active agent of an existing session. The next prompt uses
     * the new agent's system prompt, model, tools and permissions.
     */
    public Option<AgentId> switchAgent(SessionId id, String agentSelector) {
        if (id == null) throw new IllegalArgumentException("session id must not be null");
        SessionInfo info = sessions.info(id).orElse(null);
        if (info == null) return Option.none();
        if (running.containsKey(id)) {
            throw new IllegalStateException("session is currently running");
        }
        AgentId selected = resolveAgent(agentSelector);
        if (selected == null) {
            throw new IllegalArgumentException("unknown agent: " + agentSelector);
        }
        if (selected.equals(info.agent())) return Option.some(selected);

        sessions.put(new SessionInfo(id, info.projectId(), info.location(), info.title(),
                selected, info.model(), info.permissions(), info.cost(), info.tokens(),
                info.created(), clock.now(), info.idle(), info.suspended(),
                info.resumeAttempts(), info.archived(), info.ownerId()));
        journal.append(new EventDraft(id.value(), 1,
                new SessionEvent.SessionAgentSelected(id, selected, Option.some(info.agent()))));
        return Option.some(selected);
    }

    public Option<SessionInfo> session(SessionId id) {
        return sessions.info(id);
    }

    /** Read-only audit projection over security- and execution-relevant events. */
    public List<AuditEntry> audit(SessionId id, int limit) {
        int max = Math.max(1, Math.min(limit <= 0 ? 100 : limit, 1_000));
        List<StoredEvent> events = journal.history(id.value(), Seq.zero());
        List<AuditEntry> entries = new ArrayList<>();
        for (StoredEvent event : events) {
            String type = event.type();
            if (!type.startsWith("Tool") && !type.startsWith("Compaction")
                    && !type.startsWith("Execution") && !type.startsWith("Step")
                    && !type.startsWith("Permission") && !type.startsWith("Question")) {
                continue;
            }
            entries.add(new AuditEntry(event.seq().value(), type, event.time().toString(),
                    auditDetail(event.payload())));
        }
        int from = Math.max(0, entries.size() - max);
        return List.copyOf(entries.subList(from, entries.size()));
    }

    private static String auditDetail(Payload payload) {
        if (payload instanceof SessionEvent.ToolCalled event) return event.toolName().value();
        if (payload instanceof SessionEvent.ToolSucceeded event) return event.callId().value();
        if (payload instanceof SessionEvent.ToolFailed event) return event.callId().value();
        if (payload instanceof SessionEvent.PermissionDecided event) {
            return (event.action() == null || event.action().isBlank() ? "" : event.action() + " ")
                    + event.decision();
        }
        if (payload instanceof SessionEvent.QuestionAnswered event) {
            return event.questionId() + (event.answered() ? " answered" : " cancelled");
        }
        if (payload instanceof SessionEvent.StepStarted event) return event.agent().value();
        if (payload instanceof SessionEvent.ExecutionFailed event) return event.error().message();
        return "";
    }

    public record AuditEntry(long seq, String type, String time, String detail) {}

    /**
     * Rebuilds the conversation projection for one session. The projection
     * service owns the replay logic; the engine only exposes the admin path.
     */
    public ConversationProjectionService.RebuildResult rebuildConversationProjection(SessionId id) {
        return new ConversationProjectionService(journal, conversation, sessions).rebuild(id);
    }

    /** Compares the journal-derived messages with the stored projection. */
    public ConversationProjectionService.Verification verifyConversationProjection(SessionId id) {
        return new ConversationProjectionService(journal, conversation, sessions).verify(id);
    }

    /**
     * Scans the newest sessions for projection drift. Bounded so an admin
     * call cannot replay an unbounded history by accident.
     */
    public List<ProjectionDrift> scanProjectionDrift(int limit) {
        int max = Math.max(1, Math.min(limit <= 0 ? 100 : limit, 500));
        List<ProjectionDrift> drift = new ArrayList<>();
        for (SessionInfo info : sessions.list(max)) {
            ConversationProjectionService.Verification verification =
                    verifyConversationProjection(info.id());
            if (!verification.consistent()) {
                drift.add(new ProjectionDrift(info.id().value(), verification));
            }
        }
        return List.copyOf(drift);
    }

    public record ProjectionDrift(String sessionId,
                                  ConversationProjectionService.Verification verification) {
    }

    /** Operational view of the active addon/tool registration paths. */
    public Map<String, Object> addonStatus() {
        Map<String, Object> status = new java.util.LinkedHashMap<>();
        status.put("storage", storageKind);
        status.put("dbKind", dbKind);
        status.put("memoryMode", memoryMode);
        status.put("instanceMode", InstanceMode.parse(instanceMode).name().toLowerCase(java.util.Locale.ROOT));
        status.put("email", emailEnabled);
        status.put("memory", memoryEnabled);
        status.put("decision", decisionEnabled);
        status.put("provenance", provenanceEnabled);
        status.put("dataPolicy", dataPolicyEnabled);
        status.put("skills", skillsAddonEnabled);
        status.put("asyncApproval", asyncApprovalEnabled);
        status.put("workflowCommandPolicy", workflowCommandPolicyEnabled);
        status.put("factory", factoryEnabled);
        status.put("revertSnapshot", revertSnapshotEnabled);
        status.put("instructions", instructionsEnabled);
        status.put("toolContributors", addonRegistry == null
                ? List.of() : addonRegistry.toolContributors());
        status.put("serviceLoaderAddons", addonRegistry == null
                ? Map.of() : addonRegistry.serviceLoaderAddons());
        return Map.copyOf(status);
    }

    public List<PermissionRequest> pendingPermissions(SessionId id) {
        List<PermissionRequest> inMemory = permissionEngine.pending().list(id);
        if (approvalSource == null) return inMemory;
        List<PermissionRequest> merged = new ArrayList<>(inMemory);
        for (de.augmentia.oc.engine.core.port.store.PendingApprovalStore.PendingApproval durable : approvalSource.pending(id.value())) {
            boolean present = inMemory.stream().anyMatch(request ->
                    request.id().value().equals(durable.id()));
            if (present) continue;
            merged.add(new PermissionRequest(
                    PermissionRequestId.parse(durable.id()),
                    SessionId.parse(durable.sessionId()),
                    durable.action(),
                    List.of(durable.context() == null ? durable.action() : durable.context()),
                    List.of(),
                    Map.of("durable", true, "state", durable.state()),
                    null,
                    "ORPHANED".equals(durable.state())
                            ? "orphaned approval from an earlier process"
                            : "pending approval from an earlier process"));
        }
        return List.copyOf(merged);
    }

    public List<PermissionRequest> allPendingPermissions() {
        return permissionEngine.pending().list(null);
    }

    /** Pending permissions for a session plus its direct child sessions. */
    public List<PermissionRequest> pendingPermissionsForChildren(SessionId id) {
        if (id == null) return List.of();
        List<PermissionRequest> result = new ArrayList<>(pendingPermissions(id));
        for (SessionId child : subagentRegistry.children(id)) {
            result.addAll(pendingPermissions(child));
        }
        // Deduplicate by request id.
        Map<String, PermissionRequest> byId = new LinkedHashMap<>();
        for (PermissionRequest r : result) byId.putIfAbsent(r.id().value(), r);
        return List.copyOf(byId.values());
    }

    /** Pending questions for a session plus its direct child sessions. */
    public List<WebQuestionSource.Pending> pendingQuestionsForChildren(SessionId id) {
        if (id == null || questionSource == null) return List.of();
        java.util.Set<SessionId> sessions = new java.util.LinkedHashSet<>();
        sessions.add(id);
        sessions.addAll(subagentRegistry.children(id));
        return questionSource.listPending().stream()
                .filter(p -> p.session() != null && sessions.contains(p.session()))
                .toList();
    }

    public Option<ReplyOutcome> replyPermission(SessionId id, PermissionRequestId requestId,
                                                Reply reply, Option<String> feedback) {
        ProjectId project = sessions.info(id).map(SessionInfo::projectId).orElse(ProjectId.create());
        Option<ReplyOutcome> outcome = permissionEngine.reply(id, requestId, reply, feedback, project);
        if (outcome.isPresent()) {
            ReplyOutcome value = outcome.orElseThrow();
            String action = switch (value) {
                case ReplyOutcome.Once once -> once.request().action();
                case ReplyOutcome.Always always -> always.request().action();
                case ReplyOutcome.Reject reject -> reject.requests().isEmpty()
                        ? "" : reject.requests().get(0).action();
            };
            String decision = switch (value) {
                case ReplyOutcome.Once ignored -> "ONCE";
                case ReplyOutcome.Always ignored -> "ALWAYS";
                case ReplyOutcome.Reject ignored -> "REJECT";
            };
            appendAudit(id, new SessionEvent.PermissionDecided(
                    id, requestId.value(), action, decision));
        }
        return outcome;
    }

    private void appendAudit(SessionId session, SessionEvent event) {
        try {
            journal.append(new EventDraft(session.value(), 1, event));
        } catch (RuntimeException e) {
            LOG.warnf("audit event append failed for %s: %s", session.value(), e.getMessage());
        }
    }
    public void resolvePermission(SessionId id, PermissionRequestId requestId, Reply reply, Option<String> feedback) {
        LOG.infof("permission reply session=%s request=%s reply=%s", id.value(), requestId.value(), reply);        ApprovalResult result;
        if (reply == Reply.REJECT) {
            result = new ApprovalResult.Denied(feedback == null ? Option.none() : feedback);
        } else {
            result = new ApprovalResult.Approved();
        }
        approvalSource.resolve(id.value(), requestId.value(), result);
        appendAudit(id, new SessionEvent.PermissionDecided(
                id, requestId.value(), "", reply == Reply.REJECT ? "REJECT" : "ONCE"));
        // Async HITL: the prompt thread already returned. Wake the paused run
        // after the decision has been stored so it can consume the approval.
        Thread.ofVirtual().name("approval-resume-" + id.value()).start(() -> {
            try {
                resume(id);
            } catch (IllegalStateException | IllegalArgumentException e) {
                // The run may already have been resumed or terminated.
            } catch (RuntimeException e) {
                LOG.warnf("approval resume failed for %s: %s", id.value(), e.getMessage());
            }
        });
    }

    private void purgeDecidedApprovals() {
        Instant cutoff = clock.now().minus(java.time.Duration.ofDays(7));
        int deleted = 0;
        if (approvalSource != null) {
            deleted += approvalSource.deleteDecidedBefore(cutoff);
        }
        if (durableApprovalSource != null) {
            deleted += durableApprovalSource.deleteDecidedBefore(cutoff);
        }
        if (deleted > 0) LOG.infof("purged %d decided approvals", deleted);
    }

    private void purgeToolResultCache() {
        if (toolResultCache == null) return;
        Instant cutoff = clock.now().minus(java.time.Duration.ofDays(1));
        int deleted = toolResultCache.deleteCreatedBefore(cutoff);
        if (deleted > 0) LOG.infof("purged %d tool result cache entries", deleted);
    }

    private void captureSnapshot(SessionId id) {
        snapshotService().capture(id);
    }





    /**
     * Reverts the last user turn: restores the pre-turn snapshot, deletes the
     * conversation messages at and after the boundary and commits the revert
     * event. The event log stays append-only.
     */
    public RevertResult revert(SessionId id) {
        return snapshotService().revert(id);
    }

    /**
     * Estimates the context tokens that the next step would send for this
     * session. Intended for diagnostics and end-to-end compaction tests.
     */
    public int contextTokens(SessionId id) {
        if (id == null) throw new IllegalArgumentException("session id must not be null");
        SessionInfo info = sessions.info(id)
                .orElseThrow(() -> new IllegalArgumentException("unknown session: " + id));
        String agentName = agentCatalogue.nameOf(info.agent());
        EngineConfig.AgentConfig agentConfig = agentCatalogue.config(agentName);
        AgentProfile agent = agentProfile(info.agent(), agentName, agentConfig);
        ToolSnapshot snapshot = filterToolSnapshot(toolSnapshot, agentConfig);
        Prepared prepared = contextBuilder.prepare(info, agent, modelInfo(), snapshot,
                Seq.zero(), 1);
        return ContextSize.estimate(prepared);
    }

    /** Runs one manual compaction pass (keeps the last messages). */
    public de.augmentia.oc.engine.runtime.compaction.CompactionResult compact(SessionId id) {
        if (id == null) throw new IllegalArgumentException("session id must not be null");
        if (running.containsKey(id)) throw new IllegalStateException("session is currently running");
        SessionInfo info = sessions.info(id)
                .orElseThrow(() -> new IllegalArgumentException("unknown session: " + id));
        if (!compaction.hasWork(id)) {
            return new de.augmentia.oc.engine.runtime.compaction.CompactionResult.NothingToDo();
        }
        ModelRef model = preparedModel(info, modelInfo());
        Seq throughSeq = journal.lastSeq(id.value());
        return compaction.compact(id, CompactionReason.MANUAL, model,
                modelInfo().limits().context(), Option.none(), throughSeq, clock.now());
    }

    /** Background shell processes of a session. */
    public List<ProcessRegistry.Snapshot> processes(SessionId id) {
        return processRegistry == null ? List.of() : processRegistry.list(id);
    }

    public boolean killProcess(SessionId id, String processId) {
        return processRegistry != null && processRegistry.kill(id, processId);
    }

    /** Background subagent tasks of a session. */
    public List<BackgroundTasks.Snapshot> tasks(SessionId id) {
        return subagentTool == null ? List.of() : subagentTool.backgroundTasks().list(id);
    }

    public boolean cancelTask(SessionId id, String taskId) {
        return subagentTool != null && subagentTool.backgroundTasks().cancel(id, taskId);
    }

    /**
     * Message tree of a session. QOC sessions are linear; a fork creates a
     * separate session with copied messages up to the boundary.
     */

    /** Message tree of a session. */
    public SessionTreeService.SessionTree tree(SessionId id) {
        return sessionTreeService.tree(id);
    }

    /** Creates a fork with copied messages through the boundary. */
    public SessionId fork(SessionId parentId, String boundary, String directory, String agentSelector) {
        return sessionTreeService.fork(parentId, boundary, directory, agentSelector);
    }

    private String latestAssistantText(SessionId id) {
        return sessionTreeService.latestAssistantText(id);
    }

    /** Renames a session and records the event. */
    public String renameSession(SessionId id, String title) {
        if (id == null || title == null || title.isBlank()) {
            throw new IllegalArgumentException("session and title must be set");
        }
        SessionInfo info = sessions.info(id)
                .orElseThrow(() -> new IllegalArgumentException("unknown session: " + id));
        journal.append(new EventDraft(id.value(), 1, new SessionEvent.SessionRenamed(id, title)));
        sessions.put(copy(info, info.location(), title));
        return title;
    }

    /**
     * Moves the session's location metadata. The process keeps one workspace
     * (L-A); tools still resolve against the process workspace.
     */
    public String moveSession(SessionId id, String directory) {
        if (id == null || directory == null || directory.isBlank()) {
            throw new IllegalArgumentException("session and directory must be set");
        }
        SessionInfo info = sessions.info(id)
                .orElseThrow(() -> new IllegalArgumentException("unknown session: " + id));
        Path target = Path.of(directory);
        if (!target.isAbsolute()) target = Path.of(config.workspace()).resolve(directory);
        target = target.toAbsolutePath().normalize();
        Location location = new Location(target, info.projectId(), Option.none());
        journal.append(new EventDraft(id.value(), 1, new SessionEvent.SessionMoved(id, location)));
        sessions.put(copy(info, location, info.title()));
        return target.toString();
    }

    public List<SessionTools.ModelSummary> modelSummaries() {
        return List.of(new SessionTools.ModelSummary(config.model(), config.model(), config.provider()));
    }

    public List<TodoTool.Todo> todos(SessionId id) {
        return todoTool == null ? List.of() : todoTool.todos(id);
    }

    public Option<WebQuestionSource.Pending> pendingQuestion(SessionId id) {
        return questionSource != null ? questionSource.pending(id) : Option.none();
    }

    public boolean replyQuestion(SessionId id, String questionId, List<String> selected, String text) {
        boolean resolved = questionSource.resolve(id, questionId, selected, text);
        if (resolved) {
            appendAudit(id, new SessionEvent.QuestionAnswered(id, questionId, true));
        }
        return resolved;
    }

    /** Liveness is process-local; readiness also checks DB and workspace. */
    public boolean ready() {
        if (!memoryMode && !de.augmentia.oc.engine.adapter.sql.DbHealthSql.isHealthy(dataSource, 2)) {
            LOG.warnf("readiness: database check failed");
            return false;
        }
        try {
            return java.nio.file.Files.isDirectory(
                    Path.of(config.workspace()).toAbsolutePath().normalize());
        } catch (RuntimeException e) {
            LOG.warnf("readiness: workspace check failed: %s", e.getMessage());
            return false;
        }
    }

    private static SessionInfo copy(SessionInfo info, Location location, String title) {
        return new SessionInfo(info.id(), info.projectId(), location, title, info.agent(),
                info.model(), info.permissions(), info.cost(), info.tokens(), info.created(),
                Instant.now(), info.idle(), info.suspended(), info.resumeAttempts(), info.archived(), info.ownerId());
    }

    public String generateTitle(SessionId id) {
        if (titleGenerator == null) return null;
        SessionInfo info = sessions.info(id).orElse(null);
        if (info == null) return null;
        List<Message> messages = conversation.messages(id, Seq.zero());
        if (messages.isEmpty()) return null;
        String title = titleGenerator.fromConversation(messages, id, info.projectId());
        // Update the session title via a new event.
        journal.append(new EventDraft(id.value(), 1,
                new SessionEvent.SessionRenamed(id, title)));
        sessions.put(new SessionInfo(info.id(), info.projectId(), info.location(), title,
                info.agent(), info.model(), info.permissions(), info.cost(), info.tokens(),
                info.created(), clock.now(), info.idle(), info.suspended(),
                info.resumeAttempts(), info.archived(), info.ownerId()));
        return title;
    }

    public PromptResult command(SessionId id, String name, String arguments) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("command name must not be blank");
        }
        String args = arguments == null ? "" : arguments;
        Option<String> expanded = commandLoader == null ? Option.none()
                : commandLoader.expand(name, args);
        return prompt(id, expanded.orElse("/" + name + (args.isBlank() ? "" : " " + args)),
                Option.none());
    }

    public PromptResult prompt(SessionId id, String text) {
        return prompt(id, text, Option.none());
    }

    public PromptResult prompt(SessionId id, String text, Option<Schema> responseSchema) {
        if (text == null || text.isBlank()) throw new IllegalArgumentException("text must not be blank");
        LOG.infof("prompt start session=%s text=%s", id.value(), text.length() > 120 ? text.substring(0,120) + "..." : text);
        Option<SessionInfo> found = sessions.info(id);
        if (found.isEmpty()) throw new IllegalArgumentException("unknown session: " + id);

        long before = journal.lastSeq(id.value()).value();
        metrics.promptStarted();
        if (!promptSlots.tryAcquire()) {
            metrics.promptBusy();
            LOG.warnf("prompt rejected: engine saturated session=%s", id.value());
            return PromptResult.busy("engine is saturated; retry later");
        }
        Thread existing = running.putIfAbsent(id, Thread.currentThread());
        if (existing != null) {
            promptSlots.release();
            metrics.promptBusy();
            LOG.infof("prompt busy session=%s", id.value());
            return PromptResult.busy("session is currently running");
        }
        Span span = tracer().spanBuilder("engine.prompt")
                .setAttribute("session.id", id.value())
                .setAttribute("text.length", (long) text.length())
                .startSpan();
        try (Scope scope = span.makeCurrent()) {
            try {
                captureSnapshot(id);
                PromptResult r = runPrompt(id, text, null, responseSchema);
                span.setAttribute("finish", r.finish());
                span.setAttribute("usage.input_tokens", (long) r.inputTokens());
                span.setAttribute("usage.output_tokens", (long) r.outputTokens());
                switch (r.outcome()) {
                    case TurnOutcome.Completed ignored -> metrics.promptCompleted();
                    case TurnOutcome.Busy ignored -> metrics.promptBusy();
                    case TurnOutcome.Refused ignored -> metrics.promptFailed();
                    case TurnOutcome.Failed ignored -> metrics.promptFailed();
                    case TurnOutcome.Terminated ignored -> metrics.promptCancelled();
                    case TurnOutcome.Cancelled ignored -> metrics.promptCancelled();
                    case TurnOutcome.Paused ignored -> metrics.promptCompleted();
                }
                LOG.infof("prompt finish session=%s outcome=%s finish=%s in=%d out=%d", id.value(),
                        r.outcome().getClass().getSimpleName(), r.finish(), r.inputTokens(), r.outputTokens());
                return r;
            } catch (IllegalArgumentException e) {
                span.recordException(e);
                span.setStatus(StatusCode.ERROR, e.getMessage());
                throw e;
            } catch (de.augmentia.oc.engine.core.error.Aborted e) {
                span.setAttribute("outcome", "CANCELLED");
                metrics.promptCancelled();
                LOG.infof("prompt cancelled session=%s reason=%s", id.value(), e.getMessage());
                return PromptResult.cancelled();
            } catch (RuntimeException e) {
                span.recordException(e);
                span.setStatus(StatusCode.ERROR, e.getMessage());
                LOG.errorf(e, "prompt failed session=%s", id.value());
                metrics.promptFailed();
                if (Thread.currentThread().isInterrupted()) {
                    metrics.promptCancelled();
                    return PromptResult.cancelled();
                }
                return PromptResult.failed(new SessionError.Unknown("prompt_failed",
                        e.getMessage() == null ? "prompt failed" : e.getMessage()), false);
            } finally {
                running.remove(id, Thread.currentThread());
                promptSlots.release();
                publishNew(id, before);
            }
        } finally {
            span.end();
        }
    }

    public PromptResult runPrompt(SessionId id, String text) {
        return runPrompt(id, text, null, Option.none());
    }

    /** Resumes a paused session after an approval was granted. */
    public PromptResult resume(SessionId id) {
        return resume(id, null);
    }

    /**
     * Resumes a paused session with an explicit principal. Background callers
     * (for example the question-reply thread) must pass the principal captured
     * while the request scope was still active.
     */
    public PromptResult resume(SessionId id, de.augmentia.oc.engine.core.model.Principal principal) {
        if (id == null) throw new IllegalArgumentException("session id must not be null");
        // A resumed turn is user-stoppable like a fresh prompt; resume used to
        // bypass the running registry, so the Stop button was a no-op.
        return interruptibly(id, () -> resumeRegistered(id, principal));
    }

    private PromptResult resumeRegistered(SessionId id,
                                          de.augmentia.oc.engine.core.model.Principal principal) {
        // Instance affinity / claim-based takeover.
        if (sessionWorkspaces != null) {
            String owner = sessionWorkspaces.instanceId(id);
            if (owner != null && !owner.isBlank() && !owner.equals(instanceId)) {
                // Allow takeover if the owning instance hasn't updated the session
                // recently (lease expired).
                SessionInfo cur = sessions.info(id).orElse(null);
                boolean leaseExpired = cur == null || cur.updated().isBefore(
                        clock.now().minus(java.time.Duration.ofMinutes(5)));
                if (!leaseExpired) {
                    throw new IllegalStateException("session belongs to another instance: " + owner);
                }
                LOG.infof("taking over paused session %s from instance %s", id.value(), owner);
                sessionWorkspaces.put(id, sessionWorkspaces.executionMode(id),
                        sessionWorkspaces.state(id), sessionWorkspaces.workspaceRoot(id),
                        instanceId, sessionWorkspaces.retain(id));
            }
        }
        String text = pausedPrompts.get(id);
        if (text == null || text.isBlank()) {
            if (sessionWorkspaces != null) text = sessionWorkspaces.pausedPrompt(id);
        }
        if (text == null || text.isBlank()) {
            throw new IllegalStateException("session is not paused: " + id.value());
        }
        PromptResult result = runPrompt(id, text, null, Option.none(), principal);
        pausedPrompts.remove(id);
        if (sessionWorkspaces != null) {
            try { sessionWorkspaces.setPausedPrompt(id, null); } catch (RuntimeException e) { LOG.debugf("ignored: %s", e.getMessage()); }
            try { sessionWorkspaces.updateState(id, "active"); } catch (RuntimeException e) { LOG.debugf("ignored: %s", e.getMessage()); }
        }
        return result;
    }

    public PromptResult runPrompt(SessionId id, String text, AgentProfile agentOverride) {
        return runPrompt(id, text, agentOverride, Option.none());
    }

    public PromptResult runPrompt(SessionId id, String text, AgentProfile agentOverride,
                                  Option<Schema> responseSchema) {
        return runPrompt(id, text, agentOverride, responseSchema, null);
    }

    public PromptResult runPrompt(SessionId id, String text, AgentProfile agentOverride,
                                  Option<Schema> responseSchema, de.augmentia.oc.engine.core.model.Principal principal) {
        if (responseSchema == null) responseSchema = Option.none();
        if (principal == null) {
            de.augmentia.oc.engine.http.security.PrincipalContext pc = principalContext;
            if (pc != null && pc.get() != null) {
                de.augmentia.oc.engine.http.security.Principal pp = pc.get();
                java.util.Map<String, Object> safeClaims = new java.util.LinkedHashMap<>();
                if (pp.claims() != null) {
                    for (var e : pp.claims().entrySet()) {
                        if (e.getKey() != null && e.getValue() != null) safeClaims.put(e.getKey(), e.getValue());
                    }
                }
                principal = new de.augmentia.oc.engine.core.model.Principal(
                        pp.id(), pp.name(), pp.roles(), pp.groups(), safeClaims, pp.accessToken());
            } else {
                principal = de.augmentia.oc.engine.core.model.Principal.anonymous();
            }
        }
        assertSessionAccess(id, principal);
        Schema resultSchema = responseSchema.orElse(null);

        // Validate the reserved result-tool name before touching the inbox so a
        // rejected schema request does not leave a queued item behind.
        ToolSnapshot runSnapshot = toolSnapshot;
        Step runStep = step;
        Path ephemeralRoot = null;
        if (sessionWorkspaces != null && id != null
                && "ephemeral".equals(sessionWorkspaces.executionMode(id))) {
            String root = sessionWorkspaces.workspaceRoot(id);
            if (root != null && !root.isBlank()) ephemeralRoot = Path.of(root);
        }
        Path sessionRoot = ephemeralRoot;
        if (sessionRoot == null && id != null) {
            SessionInfo sessionInfo = sessions.info(id).orElse(null);
            if (sessionInfo != null && sessionInfo.location() != null) {
                sessionRoot = sessionInfo.location().directory();
            }
        }
        if (sessionRoot != null && (ephemeralRoot != null
                || workspacePath == null || !sessionRoot.equals(workspacePath))) {
            runSnapshot = buildEphemeralBaseSnapshot(sessionRoot);
        }
        if (resultSchema != null) {
            runSnapshot = SubmitResult.withTool(runSnapshot, resultSchema);
        }

        // Optional prompt-relation routing (ext-04, opt-in, fail-open). Only
        // meaningful for user prompts while the session is actually running;
        // otherwise the prompt is admitted normally.
        PromptRelation relation = PromptRelation.UNKNOWN;
        double relationConfidence = 0.0;
        Delivery delivery = Delivery.QUEUE;
        if (decisionPromptRelationEnabled && agentOverride == null && qocEngine.isActive(id)) {
            de.augmentia.oc.engine.runtime.QocEngine.PromptRelationResult classified =
                    qocEngine.classifyPromptRelationDetailed(id, text);
            relation = classified.relation();
            relationConfidence = classified.confidence();
            if (relation != PromptRelation.UNKNOWN
                    && relationConfidence >= decisionPromptRelationThreshold) {
                switch (relation) {
                    case SUPPLEMENT, CORRECTION -> {
                        // STEER would require the running turn to consume
                        // delivered inbox items between steps. The synchronous
                        // runPrompt path does not do that yet, so the message
                        // must stay QUEUE to avoid losing it.
                        delivery = Delivery.QUEUE;
                    }
                    case INDEPENDENT -> delivery = Delivery.QUEUE;
                    case CANCEL -> {
                        qocEngine.interrupt(id);
                        journal.append(new EventDraft(id.value(), 1,
                                new SessionEvent.PromptRelationClassified(id, relation,
                                        relationConfidence, Delivery.QUEUE, decisionModel)));
                        return PromptResult.cancelled();
                    }
                    case STATUS -> {
                        journal.append(new EventDraft(id.value(), 1,
                                new SessionEvent.PromptRelationClassified(id, relation,
                                        relationConfidence, Delivery.QUEUE, decisionModel)));
                        String status = latestAssistantText(id);
                        return new PromptResult("STATUS", 0, 0,
                                status.isBlank() ? "Session is running." : status, Option.none());
                    }
                    case UNKNOWN -> { /* normal admission */ }
                }
            }
        }

        InboxId inboxId = InboxId.create();
        CorrelationContext.set(inboxId.value(), id.value());
        org.jboss.logmanager.MDC.put("correlation_id", inboxId.value());
        org.jboss.logmanager.MDC.put("session_id", id.value());
        InboxItem item = new InboxItem.UserItem(text, List.of(), List.of(), List.of(), Map.of());
        sessionService.enqueue(id, inboxId, item);
        Seq enqueuedSeq = journal.lastSeq(id.value());
        sessions.putInbox(new InboxEntry(inboxId, id, item, delivery, enqueuedSeq, clock.now()));
        if (decisionPromptRelationEnabled && agentOverride == null && qocEngine.isActive(id)) {
            journal.append(new EventDraft(id.value(), 1,
                    new SessionEvent.PromptRelationClassified(id, relation,
                            relationConfidence, delivery, decisionModel)));
        }
        sessionService.deliver(id);
        SessionInfo info = sessions.info(id).orElseThrow();
        sessions.put(new SessionInfo(info.id(), info.projectId(), info.location(), info.title(),
                info.agent(), info.model(), info.permissions(), info.cost(), info.tokens(),
                info.created(), clock.now(), info.idle(), info.suspended(),
                info.resumeAttempts(), info.archived(), info.ownerId()));
        info = sessions.info(id).orElseThrow();
        LOG.debugf("runPrompt session=%s agent=%s", id.value(), info.agent());

        // The user message is written by Delivery together with InboxDelivered
        // (atomically when the journal supports it).
        String agentName = agentCatalogue.nameOf(info.agent());
        EngineConfig.AgentConfig agentConfig = agentCatalogue.config(agentName);
        AgentProfile agent = agentOverride != null ? agentOverride
                : agentProfile(info.agent(), agentName, agentConfig);
        SkillSelection skillSelection = skillSelection(agentName, text);

        // Model override from agent config
        ModelInfo model = modelInfo();
        if (agentConfig != null && agentConfig.model() != null && !agentConfig.model().isBlank()) {
            model = new ModelInfo(ModelId.of(agentConfig.model()), model.providerId(), model.variants(),
                    model.limits(), model.cost(), model.capabilities(), model.compaction(), model.transport());
        }

        // Agent-specific tool snapshot
        ToolSnapshot agentToolSnapshot = filterToolSnapshot(runSnapshot, agentConfig);
        // Subagents must not ask the user questions; the orchestrator handles
        // them if they arise anyway.
        if (subagentDepths.containsKey(id)) {
            java.util.Map<de.augmentia.oc.engine.core.model.ToolName, de.augmentia.oc.engine.core.contract.tool.ToolDefinition> filtered =
                    new java.util.LinkedHashMap<>();
            for (de.augmentia.oc.engine.core.contract.tool.ToolDefinition def : agentToolSnapshot.list()) {
                if (!"question".equalsIgnoreCase(def.effectiveName())) {
                    filtered.put(def.name(), def);
                }
            }
            agentToolSnapshot = new ToolSnapshot(filtered);
        }

        // Resolve per-agent hooks: global webhook guardrail + built-in guardrails
        // from the DB agent store (if this agent originates from there).
        // Wire ValidationHook (basic file checks after edit/write/patch) into
        // the hook chain per the "move repeated checks into the build" learning.
        de.augmentia.oc.engine.runtime.tool.validation.ValidationHook validationHook =
                new de.augmentia.oc.engine.runtime.tool.validation.ValidationHook();
        Hooks effectiveHooks = (guardrailHooks != null)
                ? new de.augmentia.oc.engine.guardrail.CompositeHooks(guardrailHooks, validationHook)
                : new de.augmentia.oc.engine.guardrail.CompositeHooks(toolHooks, validationHook);
        // Resolve per-agent built-in guardrails from the workflow agent store (if any).
        de.augmentia.oc.engine.http.spi.WorkflowAgentView storeAgent = null;
        try {
            if (workflowAgentProviderInstance != null && workflowAgentProviderInstance.isResolvable()) {
                var provider = workflowAgentProviderInstance.get();
                storeAgent = provider.find(agentName);
                if (storeAgent == null) {
                    for (de.augmentia.oc.engine.http.spi.WorkflowAgentView cand : provider.list()) {
                        if (cand == null) continue;
                        if (agentName.equalsIgnoreCase(cand.id()) || agentName.equalsIgnoreCase(cand.name())
                                || agentName.toLowerCase().contains(String.valueOf(cand.id()).toLowerCase())
                                || agentName.toLowerCase().contains(String.valueOf(cand.name()).toLowerCase())) {
                            storeAgent = cand; break;
                        }
                    }
                }
            }
        } catch (RuntimeException ignored) {}
        if (storeAgent != null) {
            java.util.List<String> gi = storeAgent.guardrailsInput();
            java.util.List<String> go = storeAgent.guardrailsOutput();
            if ((gi != null && !gi.isEmpty()) || (go != null && !go.isEmpty())) {
                Hooks builtIn = qocEngine.guardrailsFor(
                        gi == null ? java.util.List.of() : gi,
                        go == null ? java.util.List.of() : go);
                effectiveHooks = new de.augmentia.oc.engine.guardrail.CompositeHooks(effectiveHooks, builtIn);
            }
        }

        // Resolve data policy from the store agent's dataPolicyRules path (if any).
        de.augmentia.oc.engine.core.contract.permission.DataPolicy resolvedDataPolicy = null;
        if (storeAgent != null && storeAgent.dataPolicyRules() != null && !storeAgent.dataPolicyRules().isBlank()) {
            try {
                resolvedDataPolicy = de.augmentia.oc.engine.core.eval.DataPolicyRules.load(
                        java.nio.file.Path.of(storeAgent.dataPolicyRules()));
            } catch (RuntimeException ignored) {}
        }

        if (resultSchema != null) {
            PermissionGate structuredGate = request -> {
                if (!SubmitResult.TOOL_NAME.equals(request.action())) {
                    permissionGate.assertAllowed(request);
                }
            };
            ToolRuntime rt = new ToolRuntime(agentToolSnapshot,
                    effectiveAuthorizer, structuredGate, effectiveHooks, toolOutput, toolResultCache, stepTimeoutSeconds);
            if (resolvedDataPolicy != null) rt.setDataPolicy(resolvedDataPolicy);
            runStep = new Step(provider, rt);
        } else if (agentToolSnapshot != runSnapshot) {
            ToolRuntime rt = new ToolRuntime(agentToolSnapshot,
                    effectiveAuthorizer, permissionGate, effectiveHooks, toolOutput, toolResultCache, stepTimeoutSeconds);
            if (resolvedDataPolicy != null) rt.setDataPolicy(resolvedDataPolicy);
            runStep = new Step(provider, rt);
        }

        // MODE-PLAN: log synthetic message when entering/leaving plan mode (PR-7).
        if (agent.planMode()) {
            journal.append(new EventDraft(id.value(), 1,
                    new SessionEvent.SyntheticRaised(id,
                            PromptLoader.get("mode-plan-enter"), Option.none(), Map.of("mode", "plan"))));
        }

        var liveSink = (java.util.function.Consumer<de.augmentia.oc.engine.core.contract.provider.ModelEvent>) event ->
                eventBus.publishLive(id.value(), Json.encode(ContractCodec.encode(event,
                        de.augmentia.oc.engine.core.contract.provider.ModelEvent.class)));

        int llmCallNo = llmCallCounts.computeIfAbsent(id, k -> new java.util.concurrent.atomic.AtomicInteger()).getAndIncrement();
        java.util.concurrent.atomic.AtomicReference<String> llmResponseSummary =
                new java.util.concurrent.atomic.AtomicReference<>();

        int stepNo = 1;
        StepResult.Finished finished = null;
        FinishReason finishReason = FinishReason.NORMAL;
        TokenCount usage = TokenCount.zero();
        String finalText = "";
        Option<JsonValue> structured = Option.none();
        boolean submitForced = false;
        // maxSteps == 0 means no step limit; tool-call and wall-time budgets
        // still apply. A token budget of 0 disables the token limit.
        int stepBudget = agent.maxSteps() <= 0 || agent.maxSteps() == Integer.MAX_VALUE
                ? Integer.MAX_VALUE : agent.maxSteps() + 1;
        de.augmentia.oc.engine.core.eval.TurnPolicy turnPolicy =
                new de.augmentia.oc.engine.core.eval.TurnPolicy(
                        stepBudget,
                        Math.max(1, maxTurnToolCalls), Math.max(0, maxTurnTokens),
                        java.time.Duration.ofMinutes(Math.max(1, maxTurnWallMinutes)));
        int totalToolCalls = 0;
        long totalTokens = 0;
        java.util.List<de.augmentia.oc.engine.core.contract.tool.ToolCall> recentToolCalls = new java.util.ArrayList<>();
        java.time.Instant turnStarted = clock.now();
        int retryAttempts = 0;

        // Phase 1: Pre-flight checks
        if (preflightEnabled && preflightChecker != null) {
            var preflightCtx = new de.augmentia.oc.engine.runtime.resilience.PreflightChecker.PreflightContext(
                    config != null ? config.url() : null,
                    providerApiKey,
                    () -> memoryMode || de.augmentia.oc.engine.adapter.sql.DbHealthSql.isHealthy(dataSource, 3),
                    workspacePath);
            var preflightResult = preflightChecker.check(preflightCtx);
            if (!preflightResult.passed()) {
                StringBuilder msg = new StringBuilder("Pre-flight checks failed:\n");
                for (var issue : preflightResult.issues()) {
                    msg.append("  - ").append(issue.type()).append(": ").append(issue.message()).append("\n");
                }
                LOG.warn(msg.toString());
                if (webhookAlerter != null) {
                    webhookAlerter.alert(new de.augmentia.oc.engine.runtime.resilience.WebhookAlerter.Alert(
                            id.value(), "preflight", msg.toString(), null, List.of(), java.time.Instant.now()));
                }
                SessionError error = new SessionError.ProviderError("preflight", msg.toString(), null, null, null);
                CorrelationContext.clear();
        org.jboss.logmanager.MDC.clear();
        return PromptResult.failed(error, false);
            }
        }

        // Delegate core execution to QocEngine (BaseEngine) — no second loop
        de.augmentia.oc.engine.runtime.QocEngine.AgentConfig qocConfig = null;
        if (agentName != null) {
            EngineConfig.AgentConfig cfg = agentCatalogue.config(agentName);
            if (cfg != null) {
                qocConfig = new de.augmentia.oc.engine.runtime.QocEngine.AgentConfig(
                        agentName, cfg.model(), 0.3, cfg.maxSteps() > 0 ? cfg.maxSteps() : 4096, 1.0,
                        null, java.util.List.of(), java.util.List.of(), java.util.List.of(),
                        java.util.List.of(), false,
                        de.augmentia.oc.engine.core.model.Option.none());
            }
        }
        if (qocConfig == null) {
            qocConfig = new de.augmentia.oc.engine.runtime.QocEngine.AgentConfig(
                    agentName == null ? "build" : agentName, null, 0.3, 4096, 1.0, null,
                    java.util.List.of(), java.util.List.of(), java.util.List.of(), java.util.List.of(), false,
                    de.augmentia.oc.engine.core.model.Option.none());
        }

        de.augmentia.oc.engine.core.model.EngineResult qocResult =
                qocEngine.runPrompt(id, agentName == null ? "build" : agentName, text, qocConfig, false,
                        null, null, principal,
                        new de.augmentia.oc.engine.runtime.QocEngine.ExecutionOverrides(
                                agent, model, runStep, agentToolSnapshot, contextBuilder, skillSelection));

        // Map EngineResult to Quarkus types. The sealed result is the source of
        // truth; the finish string alone cannot distinguish Failed, Cancelled
        // and Paused.
        String qocFinish = qocResult.finish();
        FinishReason mappedFinish = switch (qocFinish == null ? "" : qocFinish) {
            case "LENGTH_LIMIT" -> FinishReason.LENGTH_LIMIT;
            case "CONTENT_FILTER" -> FinishReason.CONTENT_FILTER;
            case "ABORTED", "FAILED" -> FinishReason.ABORTED;
            case "UNKNOWN" -> FinishReason.UNKNOWN;
            default -> FinishReason.NORMAL;
        };

        TurnOutcome outcome;
        if (qocResult instanceof de.augmentia.oc.engine.core.model.EngineResult.Completed completed) {
            outcome = switch (mappedFinish) {
                case CONTENT_FILTER -> new TurnOutcome.Refused("content_filter",
                        "provider stopped the turn because of a content filter");
                case ABORTED -> new TurnOutcome.Cancelled();
                default -> new TurnOutcome.Completed(completed.finish(),
                        completed.inputTokens(), completed.outputTokens(),
                        completed.text(), completed.structured());
            };
        } else if (qocResult instanceof de.augmentia.oc.engine.core.model.EngineResult.Failed failed) {
            outcome = new TurnOutcome.Failed(
                    new de.augmentia.oc.engine.core.model.SessionError.Unknown(
                            "engine", failed.errorMessage()),
                    failed.retryable());
        } else if (qocResult instanceof de.augmentia.oc.engine.core.model.EngineResult.Cancelled) {
            outcome = new TurnOutcome.Cancelled();
        } else if (qocResult instanceof de.augmentia.oc.engine.core.model.EngineResult.Paused paused) {
            pausedPrompts.put(id, text);
            if (sessionWorkspaces != null) {
                try { sessionWorkspaces.setPausedPrompt(id, text); }
                catch (RuntimeException e) { LOG.debugf("cannot persist paused prompt: %s", e.getMessage()); }
            }
            outcome = new TurnOutcome.Paused(paused.approvalId(), paused.approvalUrl(), paused.text());
        } else if (qocResult instanceof de.augmentia.oc.engine.core.model.EngineResult.Busy busy) {
            outcome = new TurnOutcome.Busy(busy.errorMessage());
        } else {
            outcome = new TurnOutcome.Failed(
                    new de.augmentia.oc.engine.core.model.SessionError.Unknown(
                            "engine", "unknown EngineResult variant"),
                    false);
        }

        finalText = outcome instanceof TurnOutcome.Completed c ? c.text() : qocResult.text();
        finishReason = mappedFinish;
        usage = TokenCount.of(qocResult.inputTokens(), qocResult.outputTokens());
        structured = qocResult.structured();
        String promptFinish = outcome instanceof TurnOutcome.Completed
                ? mappedFinish.name() : qocFinish;
        PromptResult promptResult = new PromptResult(outcome, promptFinish,
                usage.input(), usage.output(), finalText, structured);

        // Persist idle outcome so the session is marked as completed/cancelled/...
        try {
            String idleOutcome = outcome instanceof TurnOutcome.Completed ? "completed"
                    : outcome instanceof TurnOutcome.Cancelled ? "cancelled"
                    : outcome instanceof TurnOutcome.Paused ? "paused"
                    : outcome instanceof TurnOutcome.Refused ? "refused"
                    : outcome instanceof TurnOutcome.Failed ? "failed"
                    : "completed";
            sessions.setIdleOutcome(id, idleOutcome);
        } catch (RuntimeException e) { LOG.debugf("ignored: %s", e.getMessage()); }

        // Generate title after the first successful prompt if not yet set.
        // Generate title after the first successful prompt if not yet set.
        // Generate title after the first successful prompt if not yet set
        // (only if the title still contains the session ID, i.e. auto-generated)
        if (info.title().matches(".*\\d{2}:\\d{2}:\\d{2}$") && !info.title().startsWith("Generated")) {
            generateTitle(id);
        }

        // Clean up empty sessions (no assistant messages produced). A paused
        // session is not empty: it has a pending question or approval and must
        // survive until the reply resumes it.
        try {
            if (!(outcome instanceof TurnOutcome.Paused)
                    && conversation.messages(id, Seq.zero()).size() <= 1) {  // only user message, no assistant response
                sessionRetention.delete(id);
                LOG.infof("deleted empty session %s", id.value());
            }
        } catch (RuntimeException e) { LOG.debugf("ignored: %s", e.getMessage()); }

        // Ephemeral one-shot cleanup.
        if (sessionWorkspaces != null && "ephemeral".equals(sessionWorkspaces.executionMode(id))) {
            if (!sessionWorkspaces.retain(id)) {
                try { sessionWorkspaces.updateState(id, "completed"); } catch (RuntimeException e) { LOG.debugf("ignored: %s", e.getMessage()); }
                if (processRegistry != null) {
                    try { processRegistry.closeSession(id); } catch (RuntimeException e) { LOG.debugf("ignored: %s", e.getMessage()); }
                }
                if (toolResultCache != null) {
                    try { toolResultCache.deleteBySession(id.value()); } catch (RuntimeException e) { LOG.debugf("ignored: %s", e.getMessage()); }
                }
                try { sessionRetention.delete(id); } catch (RuntimeException e) {
                    LOG.warn("ephemeral session delete failed: " + e.getMessage());
                    try { sessionWorkspaces.updateState(id, "cleanup_pending"); } catch (RuntimeException inner) { LOG.debugf("ignored: %s", inner.getMessage()); }
                }
                String root = sessionWorkspaces.workspaceRoot(id);
                if (root != null && !root.isBlank()) {
                    try { deleteDirectoryRecursively(Path.of(root)); } catch (RuntimeException e) {
                        LOG.warn("ephemeral dir delete failed: " + e.getMessage());
                    }
                }
                try { sessionWorkspaces.deleteWorkspace(id); } catch (RuntimeException e) { LOG.debugf("ignored: %s", e.getMessage()); }
                sessionRoles.remove(id);
            } else {
                try { sessionWorkspaces.updateState(id, "completed"); } catch (RuntimeException e) { LOG.debugf("ignored: %s", e.getMessage()); }
            }
        }
        CorrelationContext.clear();
        org.jboss.logmanager.MDC.clear();
        return promptResult;
    }

    private final java.util.Map<SessionId, Integer> subagentDepths = new java.util.concurrent.ConcurrentHashMap<>();

    private static final int MAX_CONCURRENT_SUBAGENTS = Math.max(1, Integer.getInteger(
            "engine.subagent.max-concurrent",
            Integer.parseInt(System.getenv().getOrDefault("ENGINE_SUBAGENT_MAX_CONCURRENT", "4"))));
    private static final java.util.Set<String> WORKSPACE_TOOL_NAMES = java.util.Set.of(
            "read", "write", "edit", "delete", "patch", "glob", "grep", "shell",
            "git_worktree_create", "git_worktree_list", "git_worktree_remove");
    private final java.util.concurrent.Semaphore subagentSemaphore = new java.util.concurrent.Semaphore(MAX_CONCURRENT_SUBAGENTS);
    /**
     * Serializes the read-modify-write of parent token usage. Parallel
     * subagents would otherwise overwrite each other's totals.
     */
    private final java.util.concurrent.locks.ReentrantLock subagentUsageLock =
            new java.util.concurrent.locks.ReentrantLock();

    private static String providerErrorType(de.augmentia.oc.engine.core.contract.provider.FailureKind kind) {
        if (kind == null) return "provider.unknown";
        return switch (kind) {
            case de.augmentia.oc.engine.core.contract.provider.FailureKind.Transport t -> "provider.transport";
            case de.augmentia.oc.engine.core.contract.provider.FailureKind.RateLimited ignored -> "provider.rate-limited";
            case de.augmentia.oc.engine.core.contract.provider.FailureKind.ProviderInternal ignored -> "provider.internal";
            case de.augmentia.oc.engine.core.contract.provider.FailureKind.Timeout ignored -> "provider.timeout";
            case de.augmentia.oc.engine.core.contract.provider.FailureKind.Authentication ignored -> "provider.auth";
            case de.augmentia.oc.engine.core.contract.provider.FailureKind.QuotaExceeded ignored -> "provider.quota";
            case de.augmentia.oc.engine.core.contract.provider.FailureKind.ContentPolicy ignored -> "provider.content-filter";
            case de.augmentia.oc.engine.core.contract.provider.FailureKind.UnsupportedOperation ignored -> "provider.unsupported";
            case de.augmentia.oc.engine.core.contract.provider.FailureKind.NoRoute ignored -> "provider.no-route";
            case de.augmentia.oc.engine.core.contract.provider.FailureKind.UnknownProvider ignored -> "provider.unknown";
            case de.augmentia.oc.engine.core.contract.provider.FailureKind.InvalidOutput ignored -> "provider.invalid-output";
            case de.augmentia.oc.engine.core.contract.provider.FailureKind.InvalidRequest ignored -> "provider.invalid-request";
            default -> "provider.unknown";
        };
    }

    private static de.augmentia.oc.engine.core.contract.permission.AskMode parseAskMode(String value) {
        if (value == null || value.isBlank()) return de.augmentia.oc.engine.core.contract.permission.AskMode.DENY;
        return switch (value.trim().toLowerCase()) {
            case "allow" -> de.augmentia.oc.engine.core.contract.permission.AskMode.ALLOW;
            case "interactive" -> de.augmentia.oc.engine.core.contract.permission.AskMode.INTERACTIVE;
            default -> de.augmentia.oc.engine.core.contract.permission.AskMode.DENY;
        };
    }

    /**
     * Optional permission-defaults YAML (qoc-config/permissions/defaults.yaml).
     * Returns null when unset or missing, so the hardcoded defaults apply.
     */
    private java.nio.file.Path permissionDefaultsFile() {
        String path = permissionDefaultsPathProperty == null ? ""
                : permissionDefaultsPathProperty.orElse("");
        path = path == null ? "" : path.trim();
        if (path.isEmpty()) return null;
        java.nio.file.Path candidate = java.nio.file.Path.of(path);
        return java.nio.file.Files.isRegularFile(candidate) ? candidate : null;
    }

    AgentProfile agentProfile(AgentId id, String name, EngineConfig.AgentConfig config) {
        // Agent-specific rules override defaults (last matching rule wins).
        List<Rule> rules = new ArrayList<>(ContextBuilder.defaults(permissionDefault, permissionDefaultsFile()));
        if (config != null && !config.permissions().isEmpty()) {
            rules.addAll(config.permissions());
        }
        // Workflow-store agents (no EngineConfig.AgentConfig) carry their own
        // permission rules in the unified store; fold them in so presets work.
        if (config == null) {
            try {
                if (workflowAgentProviderInstance != null && workflowAgentProviderInstance.isResolvable()) {
                    de.augmentia.oc.engine.http.spi.WorkflowAgentView wa =
                            workflowAgentProviderInstance.get().find(name);
                    if (wa != null && wa.permissions() != null && !wa.permissions().isEmpty()) {
                        rules.addAll(wa.permissions());
                    }
                }
            } catch (RuntimeException ignored) {}
        }
        rules = withSkillRules(name, rules);
        int maxSteps = config == null ? 0 : config.maxSteps();
        Option<String> system = config == null ? Option.none() : Option.of(config.system());
        String mode = config == null ? "all" : config.mode();
        // Subagents always run in deny mode (no questions)
        de.augmentia.oc.engine.core.contract.permission.AskMode askMode =
                "subagent".equalsIgnoreCase(mode)
                        ? de.augmentia.oc.engine.core.contract.permission.AskMode.DENY
                        : null; // inherit global
        if (askMode != null && permissionEngine != null) {
            permissionEngine.registerAgentAskMode(id, askMode);
        }
        List<de.augmentia.oc.engine.core.eval.VerifyRule> verifyOnStop =
                config == null ? List.of() : config.verifyOnStop();
        return AgentProfile.forAgent(id, system, maxSteps, rules, name, askMode, verifyOnStop);
    }

    /**
     * Adds the per-agent skill allow/deny list as permission rules. The rules
     * only match the {@code skill} action, so tool permissions are untouched.
     *
     * <p>The order is intentional: a later matching rule wins, so an allow
     * list is expressed as {@code deny *} followed by the allowed patterns.</p>
     */
    private List<Rule> withSkillRules(String agentName, List<Rule> base) {
        if (agentName == null) return base;
        EngineConfig.AgentSkillsConfig skills = agentCatalogue == null
                ? (config == null ? null : config.agentSkills(agentName))
                : agentCatalogue.agentSkills(agentName);
        if (skills == null || !skills.enabled()) return base;
        List<Rule> rules = new ArrayList<>(base);
        if (!skills.allow().isEmpty()) {
            rules.add(new Rule("skill", "*", Effect.DENY));
            for (String pattern : skills.allow()) {
                rules.add(new Rule("skill", pattern, Effect.ALLOW));
            }
        }
        for (String pattern : skills.deny()) {
            rules.add(new Rule("skill", pattern, Effect.DENY));
        }
        return List.copyOf(rules);
    }

    /**
     * Builds the per-agent skill selection for the prompt. Returns
     * {@code null} when the agent has no {@code skills} block, which keeps the
     * previous behaviour.
     */
    private SkillSelection skillSelection(String agentName, String query) {
        if (agentName == null) return null;
        EngineConfig.AgentSkillsConfig skills = agentCatalogue == null
                ? (config == null ? null : config.agentSkills(agentName))
                : agentCatalogue.agentSkills(agentName);
        if (skills == null) return null;
        // An explicitly configured but disabled skill block must not fall back
        // to the global block. It means "no skills in this prompt", while the
        // skill tool remains separately controlled by filterToolSnapshot().
        return skills.toPolicy().selection(query);
    }

    /**
     * A subagent call is only successful when the child turn actually
     * completed. Failed, cancelled, refused and paused outcomes must be
     * propagated as tool failures instead of being returned as result text.
     */
    static void requireSubagentCompleted(String agentName, PromptResult result) {
        if (result == null) {
            throw new IllegalStateException("subagent " + agentName + " returned no result");
        }
        if (result.outcome() instanceof TurnOutcome.Completed) {
            return;
        }
        String detail = result.text() == null ? "" : result.text().strip();
        if (detail.length() > 500) {
            detail = detail.substring(0, 500) + "…";
        }
        String outcome = result.outcome() == null
                ? "unknown" : result.outcome().getClass().getSimpleName();
        throw new IllegalStateException("subagent " + agentName + " did not complete: "
                + result.finish() + " (" + outcome + ")"
                + (detail.isBlank() ? "" : ": " + detail));
    }

    /**
     * Adds the usage of a finished subagent to its parent session. The
     * read-modify-write runs under a lock because a parallel batch can finish
     * several children at the same time; without it the last writer wins and
     * token totals drift.
     */
    private void accumulateSubagentUsage(SessionId parent, long inputTokens, long outputTokens) {
        accumulateSubagentUsage(sessions, parent, inputTokens, outputTokens,
                clock.now(), subagentUsageLock);
    }

    /**
     * Testable core of {@link #accumulateSubagentUsage(SessionId, long, long)}.
     * The caller supplies the shared lock so concurrent subagent runs cannot
     * lose each other's token deltas.
     */
    static void accumulateSubagentUsage(SessionStore sessions, SessionId parent,
                                        long inputTokens, long outputTokens,
                                        java.time.Instant now,
                                        java.util.concurrent.locks.Lock lock) {
        if (sessions == null || parent == null || lock == null
                || (inputTokens <= 0 && outputTokens <= 0)) {
            return;
        }
        lock.lock();
        try {
            SessionInfo parentInfo = sessions.info(parent).orElse(null);
            if (parentInfo == null) return;
            sessions.put(new SessionInfo(parentInfo.id(), parentInfo.projectId(), parentInfo.location(),
                    parentInfo.title(), parentInfo.agent(), parentInfo.model(), parentInfo.permissions(),
                    parentInfo.cost(),
                    TokenCount.of(parentInfo.tokens().input() + inputTokens,
                            parentInfo.tokens().output() + outputTokens),
                    parentInfo.created(), now,
                    parentInfo.idle(), parentInfo.suspended(), parentInfo.resumeAttempts(),
                    parentInfo.archived(), parentInfo.ownerId()));
        } finally {
            lock.unlock();
        }
    }

    public SubagentRunner.SubagentResult runSubagent(SessionId parent, String agentName, String prompt, int depth,
                                                    de.augmentia.oc.engine.core.model.Principal principal) {
        if (principal == null) principal = de.augmentia.oc.engine.core.model.Principal.anonymous();
        AgentId agentId = agentCatalogue.resolve(agentName);
        if (agentId == null) {
            throw new IllegalArgumentException("unknown subagent: " + agentName);
        }
        if (!agentCatalogue.isSubagent(agentName)) {
            throw new IllegalArgumentException("agent cannot run as subagent: " + agentName);
        }
        List<String> parentRoles = sessionRoles.getOrDefault(parent, List.of());
        if (!agentAllowed(agentName, parentRoles)) {
            throw new IllegalArgumentException("agent not allowed: " + agentName);
        }
        // Recursion protection
        int parentDepth = subagentDepths.getOrDefault(parent, 0);
        if (parentDepth >= 2) {
            throw new IllegalStateException("subagent depth limit reached (max 2)");
        }

        // Resource contention: acquire permit (timeout 5 min)
        try {
            if (!subagentSemaphore.tryAcquire(5, java.util.concurrent.TimeUnit.MINUTES)) {
                throw new IllegalStateException("subagent concurrency limit reached");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while waiting for subagent slot");
        }

        // Track this run as a background task so the UI can show it immediately
        // (sync and async subagents share the same task registry).
        String taskId = null;
        BackgroundTasks tasks = (subagentTool == null) ? null : subagentTool.backgroundTasks();
        if (tasks != null) {
            taskId = tasks.create(parent, agentName);
            tasks.attach(taskId, Thread.currentThread());
        }

        try {
            Path directory = Path.of(config.workspace()).toAbsolutePath().normalize();
            SessionInfo parentInfo = sessions.info(parent).orElse(null);
            ProjectId childProject = parentInfo == null ? projectIdFor(directory) : parentInfo.projectId();
            Location location = new Location(directory, childProject, Option.none());
            AgentProfile agent = agentProfile(agentId, agentName, agentCatalogue.config(agentName));

            SessionId child = sessionService.create(location, agentId, Option.none(), clock.now(), parent);
            sessions.put(new SessionInfo(child, location.projectId(), location, "Subagent: " + agentName, agentId,
                    Option.none(), List.of(), Money.zero(), TokenCount.zero(), clock.now(), clock.now(),
                    Option.none(), Option.none(), 0, Option.none(),
                    sessions.info(parent).map(SessionInfo::ownerId).orElse("")));

            subagentDepths.put(child, parentDepth + 1);
            sessionRoles.put(child, parentRoles);
            subagentRegistry.registerChild(parent, child);

            // Notify UI that the subagent started (with child session id).
            if (taskId != null) {
                try {
                    eventBus.publishLive(parent.value(), "{\"_type\":\"SubagentStarted\",\"id\":\"" + taskId
                            + "\",\"agent\":\"" + agentName + "\",\"childSession\":\"" + child.value() + "\"}");
                } catch (RuntimeException e) { LOG.debugf("ignored: %s", e.getMessage()); }
            }

            PromptResult result = null;
            try {
                String subagentPrompt = "You are a subagent. Do not ask the user questions; "
                        + "make reasonable assumptions and report your result back.\n\n" + prompt;
                result = runPrompt(child, subagentPrompt, agent, de.augmentia.oc.engine.core.model.Option.none(), principal);
                requireSubagentCompleted(agentName, result);

                // Token accumulation: add subagent usage to parent session.
                accumulateSubagentUsage(parent, result.inputTokens(), result.outputTokens());

                String text = result.text() == null || result.text().isBlank()
                        ? "Subagent completed with no text output."
                        : result.text();
                SubagentRunner.SubagentResult out = new SubagentRunner.SubagentResult(text, result.inputTokens() > 0
                        ? TokenCount.of(result.inputTokens(), result.outputTokens())
                        : TokenCount.zero(), child);

                if (tasks != null && taskId != null) {
                    tasks.succeed(taskId, out);
                    try {
                        eventBus.publishLive(parent.value(), "{\"_type\":\"SubagentFinished\",\"id\":\"" + taskId
                                + "\",\"state\":\"succeeded\",\"text\":" + Json.encode(new JsonValue.Str(text)) + "}");
                    } catch (RuntimeException e) { LOG.debugf("ignored: %s", e.getMessage()); }
                }
                return out;
            } catch (Throwable t) {
                if (tasks != null && taskId != null) {
                    boolean cancelled = (t instanceof InterruptedException) || Thread.currentThread().isInterrupted();
                    if (cancelled) {
                        tasks.cancel(parent, taskId);
                        try {
                            eventBus.publishLive(parent.value(), "{\"_type\":\"SubagentCancelled\",\"id\":\"" + taskId + "\"}");
                        } catch (RuntimeException e) { LOG.debugf("ignored: %s", e.getMessage()); }
                    } else {
                        tasks.fail(taskId, t);
                        String msg = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                        try {
                            eventBus.publishLive(parent.value(), "{\"_type\":\"SubagentFinished\",\"id\":\"" + taskId
                                    + "\",\"state\":\"failed\",\"text\":" + Json.encode(new JsonValue.Str(msg)) + "}");
                        } catch (RuntimeException e) { LOG.debugf("ignored: %s", e.getMessage()); }
                    }
                }
                if (t instanceof RuntimeException re) throw re;
                if (t instanceof Error e) throw e;
                throw new RuntimeException(t);
            }
        } finally {
            subagentSemaphore.release();
        }
    }

    /** Returns the OpenTelemetry tracer, or a no-op tracer when OTEL is disabled. */
    private Tracer tracer() {
        if (tracerInstance != null && tracerInstance.isResolvable()) {
            return tracerInstance.get();
        }
        return io.opentelemetry.api.trace.TracerProvider.noop().get("qoc");
    }

    public List<StoredEvent> events(SessionId id, long after) {
        return journal.history(id.value(), Seq.of(Math.max(0, after)));
    }

    /**
     * Bounded replay: returns the oldest events after the cursor, up to the
     * limit. A client with a larger backlog pages by reconnecting with the
     * sequence of the last received event.
     */
    public List<StoredEvent> events(SessionId id, long after, int limit) {
        int max = Math.max(1, Math.min(limit, 10_000));
        List<StoredEvent> all = journal.history(id.value(), Seq.of(Math.max(0, after)));
        if (all.size() <= max) return all;
        return List.copyOf(all.subList(0, max));
    }

    public List<Message> messages(SessionId id) {
        return conversation.messages(id, Seq.zero());
    }

    public boolean interrupt(SessionId id) {
        return interruptAll(id, new java.util.HashSet<>()) > 0;
    }

    /**
     * Runs a turn under the interrupt registry when it does not go through
     * {@link #prompt} (team chat, resume). Reentrant for the same thread and
     * session, so a nested call does not remove the outer registration.
     */
    public <T> T interruptibly(SessionId id, java.util.function.Supplier<T> work) {
        if (id == null || work == null) throw new IllegalArgumentException("id and work must not be null");
        Thread existing = running.putIfAbsent(id, Thread.currentThread());
        boolean registered = existing == null;
        if (existing != null && existing != Thread.currentThread()) {
            throw new IllegalStateException("session is currently running");
        }
        try {
            return work.get();
        } finally {
            if (registered) running.remove(id, Thread.currentThread());
        }
    }

    private int interruptAll(SessionId id, java.util.Set<SessionId> visited) {
        if (id == null || !visited.add(id)) return 0;
        int count = 0;
        Thread thread = running.get(id);
        if (thread != null) {
            thread.interrupt();
            count++;
        }
        // Cancel background tasks owned by this session.
        if (subagentTool != null) {
            try {
                for (BackgroundTasks.Snapshot t : subagentTool.backgroundTasks().list(id)) {
                    if (t.running()) {
                        subagentTool.backgroundTasks().cancel(id, t.id());
                        count++;
                    }
                }
            } catch (RuntimeException e) { LOG.debugf("ignored: %s", e.getMessage()); }
        }
        // Cascade to direct child sessions (tracked in the runtime registry).
        for (SessionId child : subagentRegistry.children(id)) {
            count += interruptAll(child, visited);
        }
        return count;
    }

    public boolean isRunning(SessionId id) {
        if (id == null) return false;
        if (running.containsKey(id)) return true;
        for (SessionId c : subagentRegistry.children(id)) {
            if (isRunning(c)) return true;
        }
        if (subagentTool != null) {
            try {
                for (BackgroundTasks.Snapshot t : subagentTool.backgroundTasks().list(id)) {
                    if (t.running()) return true;
                }
            } catch (RuntimeException e) { LOG.debugf("ignored: %s", e.getMessage()); }
        }
        return false;
    }

    public synchronized void reloadConfig() {
        config.reload();
        agentCatalogue.reload();
        Path workspacePath = Path.of(config.workspace()).toAbsolutePath().normalize();
        List<Path> skillRoots = skillsEnabledProperty
                ? de.augmentia.oc.engine.runtime.skill.SkillRoots.resolve(
                        workspacePath, skillsWorkspaceOnly, skillsLoadWorkspace,
                        skillsLoadGlobal, skillsLoadQocConfig,
                        qocConfigDirProperty.orElse(""), config.skillPaths(),
                        skillsRootsProperty.orElse(""))
                : List.of();
        SkillCatalog newSkillCatalog = skillsEnabledProperty
                ? SkillCatalog.of(new SkillScanner(fileSystem).loadRoots(skillRoots, new SkillParser()),
                        config.skillAllow(), config.skillDeny(), config.skillMax())
                : SkillCatalog.empty();
        skillCatalog = newSkillCatalog;
        registry.register(SkillTool.definition(skillCatalog));
        registry.register(SkillTool.listDefinition(skillCatalog));
        allowAll = List.of(new Rule("*", "*", Effect.ALLOW));
        if (undoSupport != null) undoSupport.rebuild();
        toolSnapshot = registry.snapshot(allowAll);
        toolRuntime = new ToolRuntime(toolSnapshot, effectiveAuthorizer,
                permissionGate, toolHooks, toolOutput, toolResultCache, stepTimeoutSeconds);
        toolRuntimeRef.set(toolRuntime);
        step = new Step(provider, toolRuntime);
        if (qocEngine != null) qocEngine.setStep(step);
        contextBuilder = new ContextBuilder(conversation, skillCatalog, instructionLoader,
                instructions == null ? Option.none() : Option.some(instructions), config.skillFilter(),
                ContextBuilder.defaults(permissionDefault, permissionDefaultsFile()));
        LOG.infof("context builder skill(s) after reload: %d", contextBuilder.skillCount());
        if (qocEngine != null) {
            qocEngine.setGlobalToolSnapshot(toolSnapshot);
            qocEngine.setContextBuilder(contextBuilder);
        }
        if (contextBuilder != null && qocEngine != null) contextBuilder.setDecisionModel(qocEngine.decisionModel());
        LOG.infof("reloaded config: %d agent(s), %d skill(s)",
                agentCatalogue.list().size(), skillCatalog.all().size());
        // SSOT: re-import QOC agents into the unified store after reload.
        if (workflowLifecycleInstance != null && workflowLifecycleInstance.isResolvable()) {
            try {
                workflowLifecycleInstance.get().importAgents();
            } catch (RuntimeException e) {
                LOG.warnf("agent store re-import failed: %s", e.getMessage());
            }
        }
    }

    public synchronized void reloadWorkspace(String newWorkspace, String user, boolean isAdmin) {
        if (newWorkspace == null || newWorkspace.isBlank()) {
            throw new IllegalArgumentException("workspace must not be blank");
        }
        java.nio.file.Path normalized = java.nio.file.Path.of(newWorkspace).toAbsolutePath().normalize();
        try {
            normalized = normalized.toRealPath();
        } catch (java.io.IOException ignored) {
            // Allow a not-yet-existing path to be validated below.
        }
        // Determine the allowed base based on user role.
        // Admin: can switch to /data/workspace (all user workspaces).
        // Regular user: can only switch within their own workspace.
        java.nio.file.Path allowedBase = workspaceBase;
        if (user != null && !user.isBlank() && !"opencode".equalsIgnoreCase(user)
                && !"anonymous".equalsIgnoreCase(user) && !"local".equalsIgnoreCase(user)) {
            if (!isAdmin) {
                // Regular user: base is their own workspace
                java.nio.file.Path userBase = workspaceBase.resolve("user-ws").resolve(user).normalize();
                if (userBase.startsWith(workspaceBase)) {
                    allowedBase = userBase;
                }
            } else {
                // Admin: base is workspaceBase itself, so they can see all user workspaces
                if (workspaceBase != null) {
                    allowedBase = workspaceBase;
                }
            }
        }
        // A project folder may only be switched to a subdirectory of the
        // allowed base workspace.
        if (allowedBase != null && !de.augmentia.oc.engine.runtime.tool.fs.FileAccess.isUnder(allowedBase, normalized)) {
            throw new IllegalArgumentException("workspace must be inside " + allowedBase + ": " + normalized);
        }
        if (!java.nio.file.Files.isDirectory(normalized)) {
            throw new IllegalArgumentException("workspace directory does not exist: " + normalized);
        }
        if (!java.nio.file.Files.isReadable(normalized) || !java.nio.file.Files.isWritable(normalized)) {
            throw new IllegalArgumentException("workspace directory must be readable and writable: " + normalized);
        }
        config.setWorkspace(normalized.toString());
        workspacePath = normalized;
        buildWorkspaceRuntime();
        // Reload agents/skills/settings from the new workspace so that
        // project-level definitions (when workspace settings are enabled)
        // take effect instead of keeping the previous workspace's agents.
        reloadConfig();
        LOG.infof("workspace reloaded: %s", normalized);
    }


    public synchronized void reloadWorkspace(String newWorkspace) {
        reloadWorkspace(newWorkspace, null, false);
    }

    public void createAgent(String name, String content) {
        agentCatalogueService().createAgent(name, content);
    }

    public void deleteAgent(String name) {
        agentCatalogueService().deleteAgent(name);
    }

    /**
     * Fetches a single agent definition from the configured source server.
     * Used by serverless instances to run an agent for exactly one MCP call;
     * the caller materialises it and removes it again afterwards.
     *
     * @return the agent definition in {@code settings.json} shape, or
     *         {@code null} when no source is configured or the agent cannot
     *         be fetched
     */
    public java.util.Map<String, Object> fetchAgentConfig(String name, String callerToken) {
        return agentCatalogueService().fetchAgentConfig(name, callerToken);
    }

    /** Returns the full agent definition in {@code settings.json} shape. */
    public de.augmentia.oc.engine.core.json.JsonValue.Obj agentConfig(String name) {
        return agentCatalogueService().agentConfig(name);
    }

    /**
     * Materialises an agent fetched from the server for one MCP call. The
     * caller must call {@link #removeTransientAgent(String)} afterwards.
     */
    public void defineTransientAgent(String name, java.util.Map<String, Object> config) {
        agentCatalogueService().defineTransientAgent(name, config);
    }

    /** Materialises an in-memory agent for one MCP call (no filesystem access). */
    public void defineTransientAgent(String name, EngineConfig.AgentConfig cfg,
                                     EngineConfig.AgentSkillsConfig skills) {
        agentCatalogueService().defineTransientAgent(name, cfg, skills);
    }

    /** Removes an agent that was materialised for a single MCP call. */
    public void removeTransientAgent(String name) {
        agentCatalogueService().removeTransientAgent(name);
    }

    /** Returns true when the agent is already part of the local catalogue. */
    public boolean hasAgent(String name) {
        return agentCatalogueService().hasAgent(name);
    }

    /**
     * Serverless mode flag. Exposed as a method so callers never touch the
     * {@link EngineConfig} field through the CDI client proxy.
     */
    public boolean isServerlessMode() {
        return config != null && config.isServerlessMode();
    }

    /** Returns the immutable base workspace directory set at startup. */
    public java.nio.file.Path workspaceBase() {
        return workspaceBase;
    }

    /**
     * Registry role flag. A registry QOC instance only serves the agent
     * catalogue/authoring API and must not execute prompts.
     */
    public boolean isRegistryMode() {
        return config != null && config.isRegistryMode();
    }

    /** Whether agent authoring (create/update/delete) is allowed. */
    public boolean isAgentAuthoringEnabled() {
        return config == null || config.agentAuthoringEnabled();
    }

    public List<java.util.Map<String, Object>> availableTools() {
        if (toolSnapshot == null) return List.of();
        List<java.util.Map<String, Object>> result = new ArrayList<>();
        for (de.augmentia.oc.engine.core.contract.tool.ToolDefinition def : toolSnapshot.list()) {
            result.add(Map.of("name", def.effectiveName(),
                    "namespace", def.options().namespace().orElse("")));
        }
        return result;
    }

    public List<String> a2aToolNames() {
        if (a2aConfig == null) return List.of();
        List<String> result = new ArrayList<>();
        for (de.augmentia.oc.engine.runtime.tool.a2a.A2AToolProvider.A2AEndpoint ep : a2aConfig.endpoints()) {
            result.add(de.augmentia.oc.engine.runtime.tool.a2a.A2AToolProvider.toolName(ep, null));
        }
        return result;
    }


    public List<AgentCatalogue.AgentDto> agents() {
        return agentCatalogueService().agents();
    }

    /**
     * Returns true when the given principal roles may use the agent selected by
     * name or id. Unknown selectors return true so the normal 404/fallback
     * handling remains in charge.
     */
    public boolean agentAllowed(String agentSelector, List<String> principalRoles) {
        return agentCatalogueService().agentAllowed(agentSelector, principalRoles);
    }

    public String agentContent(String name) {
        return agentCatalogueService().agentContent(name);
    }

    public String agentHash(String name) {
        return agentCatalogueService().agentHash(name);
    }

    public String agentUpdatedAt(String name) {
        return agentCatalogueService().agentUpdatedAt(name);
    }

    /** Listed skills (description set, autoinvoke enabled), sorted by ID. */
    public List<SkillDto> skills() {
        return skills(false);
    }

    /** @param includeHidden include skills hidden from the prompt */
    public List<SkillDto> skills(boolean includeHidden) {
        List<de.augmentia.oc.engine.runtime.skill.Skill> skills =
                includeHidden ? skillCatalog.all() : skillCatalog.listed();
        return skills.stream()
                .map(skill -> new SkillDto(skill.id().value(), skill.name(),
                        skill.description(), skill.listed()))
                .toList();
    }

    public record SkillDto(String id, String name, String description, boolean listed) {}

    public String agentName(AgentId id) {
        return agentCatalogueService().agentName(id);
    }

    public List<String> mcpServerNames() {
        return mcp.serverNames();
    }

    public String mcpStatus(String name) {
        return mcp.status(name);
    }

    public String mcpError(String name) {
        return mcp.error(name);
    }

    public String mcpAuthorizationUrl(String name, String clientId, String redirectUri) {
        String effectiveClient = clientId == null || clientId.isBlank() ? "opencode" : clientId;
        String effectiveRedirect = redirectUri == null || redirectUri.isBlank()
                ? "http://127.0.0.1:8080/api/mcp/" + name + "/callback"
                : redirectUri;
        return mcp.manager().client(name) instanceof de.augmentia.oc.engine.runtime.tool.mcp.McpDiscoveryClient discovery
                ? discovery.authorizationUrl(effectiveClient, effectiveRedirect, "state-" + System.currentTimeMillis())
                : null;
    }

    public void mcpAuthenticate(String name, String code, String redirectUri, String clientId, String clientSecret) {
        String effectiveClient = clientId == null || clientId.isBlank() ? "opencode" : clientId;
        String effectiveRedirect = redirectUri == null || redirectUri.isBlank()
                ? "http://127.0.0.1:8080/api/mcp/" + name + "/callback"
                : redirectUri;
        mcp.authenticate(name, code, effectiveRedirect, effectiveClient,
                clientSecret == null ? "" : clientSecret);
    }

    public ConfigDto config() {
        return new ConfigDto(config.provider(), config.model(), config.workspace());
    }

    public List<EngineConfig.ConfigEntry> configEntries() {
        return config.entries();
    }

    public ModelDto model() {
        return new ModelDto(config.provider(), config.model(), 128_000, 8_192);
    }

    public LocationDto location() {
        SessionId first = listSessions().stream().map(SessionInfo::id).findFirst().orElse(null);
        Path directory = Path.of(config.workspace()).toAbsolutePath().normalize();
        String project = first == null ? ProjectId.create().value()
                : sessions.info(first).map(info -> info.projectId().value()).orElse(ProjectId.create().value());
        return new LocationDto(directory.toString(),
                new ProjectDto(project, directory.toString(), directory.toString()));
    }

    public List<SessionInfo> listSessions() {
        return listSessions(null, true);
    }

    /**
     * Whether the agent produced any message after {@code since}. Used by the
     * team undo window: an agent that already worked is archived, not removed.
     */
    public boolean hasTurnsSince(de.augmentia.oc.engine.core.model.AgentId agent,
                                 java.time.Instant since) {
        if (agent == null || since == null) return false;
        for (SessionInfo info : listSessions()) {
            if (!agent.equals(info.agent())) continue;
            for (de.augmentia.oc.engine.core.model.Message message : messages(info.id())) {
                if (message.time().isAfter(since)) return true;
            }
        }
        return false;
    }

    /** Lists sessions visible to the given user (admins see all). */
    public List<SessionInfo> listSessions(String user, boolean isAdmin) {
        return sessions.list(200).stream()
                .filter(info -> isAdmin || isOwner(info, user))
                .sorted(java.util.Comparator.comparing(SessionInfo::updated).reversed())
                .limit(25)
                .toList();
    }

    /**
     * Per-user ownership check. New sessions carry an explicit owner id; legacy
     * sessions fall back to the workspace directory layout.
     * "anonymous", "opencode" and "local" share the installation base directory.
     */
    public boolean isOwner(SessionInfo info, String user) {
        if (info == null || user == null || user.isBlank()) {
            return false;
        }
        String normalizedUser = user.trim();
        if (info.ownerId() != null && !info.ownerId().isBlank()) {
            return info.ownerId().equals(normalizedUser);
        }
        java.nio.file.Path base = (workspaceBase != null ? workspaceBase : java.nio.file.Path.of(config.workspace())).toAbsolutePath().normalize();
        java.nio.file.Path userBase = base;
        if (!"opencode".equalsIgnoreCase(normalizedUser)
                && !"anonymous".equalsIgnoreCase(normalizedUser)
                && !"local".equalsIgnoreCase(normalizedUser)) {
            java.nio.file.Path candidate = base.resolve("user-ws").resolve(normalizedUser).normalize();
            if (candidate.startsWith(base)) {
                userBase = candidate;
            }
        }
        java.nio.file.Path sessionDir = info.location().directory().toAbsolutePath().normalize();
        return sessionDir.startsWith(userBase);
    }

    private static ProjectId projectIdFor(Path directory) {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(directory.toAbsolutePath().normalize().toString()
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return ProjectId.parse("prj_" + java.util.HexFormat.of().formatHex(hash));
        } catch (java.security.NoSuchAlgorithmException e) {
            return ProjectId.create();
        }
    }

    private void assertSessionAccess(SessionId id,
                                     de.augmentia.oc.engine.core.model.Principal principal) {
        if (id == null || principal == null || principal.id() == null
                || principal.id().isBlank() || "anonymous".equalsIgnoreCase(principal.id())) {
            return;
        }
        SessionInfo info = sessions.info(id).orElse(null);
        if (info == null) return;
        boolean admin = AgentAccess.hasRole(principal.roles(), "admin");
        if (!admin && !isOwner(info, principal.id())) {
            throw new jakarta.ws.rs.ForbiddenException("session access denied: " + id.value());
        }
    }

    public record LocationDto(String directory, ProjectDto project) {}

    public record ProjectDto(String id, String directory, String canonical) {}


    private void publishNew(SessionId id, long before) {
        journal.history(id.value(), Seq.of(Math.max(0, before))).forEach(eventBus::publish);
    }

    /** Workspace file API; resources should use this service directly. */
    public WorkspaceFileService workspaceFiles() {
        return workspaceFileService;
    }

    private SnapshotService snapshotService() {
        if (snapshotService == null) {
            snapshotService = new SnapshotService(
                    () -> Path.of(config.workspace()),
                    () -> revertSnapshotEnabled,
                    snapshots, revert, conversation, id -> running.containsKey(id));
        }
        return snapshotService;
    }

    private AgentCatalogueService agentCatalogueService() {
        if (agentCatalogueService == null) {
            agentCatalogueService = new AgentCatalogueService(config, agentCatalogue, this::reloadConfig);
        }
        return agentCatalogueService;
    }

    private de.augmentia.oc.engine.core.port.store.HumanTaskStore humanTaskStore() {
        de.augmentia.oc.engine.core.wiring.StorageKind kind = storageConfigField == null
                ? de.augmentia.oc.engine.core.wiring.StorageKind.MEMORY
                : storageConfigField.defaultKind();
        return switch (kind) {
            case MEMORY -> new de.augmentia.oc.engine.adapter.memory.InMemoryHumanTasks();
            case SQLITE -> new de.augmentia.oc.engine.adapter.sqlite.SqliteHumanTasks(dataSource);
            case POSTGRES -> new de.augmentia.oc.engine.adapter.sql.SqlHumanTasks(dataSource);
        };
    }

    private Path workspaceRoot() {
        return Path.of(config.workspace()).toAbsolutePath().normalize();
    }

    private Path resolvePath(String path) {
        if (path == null || path.isBlank()) throw new IllegalArgumentException("path must not be blank");
        Path root = workspaceRoot();
        Path resolved = root.resolve(path).normalize();
        if (!resolved.startsWith(root)) {
            throw new IllegalArgumentException("path escapes workspace: " + path);
        }
        return resolved;
    }

    public Map<String, Object> health() {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("status", "ok");
        m.put("role", config.role());
        m.put("mode", config.mode());
        m.put("provider", config.provider());
        m.put("model", config.model());
        m.put("workspace", config.workspace());
        return m;
    }

    public String encode(StoredEvent event) {
        return Json.encode(JsonValue.of(Map.of(
                "seq", JsonValue.of(event.seq().value()),
                "type", JsonValue.of(event.type()),
                "version", JsonValue.of(event.version()),
                "data", codec.encode(event.payload()),
                "created", JsonValue.of(event.time().toString()))));
    }

    private ModelRef preparedModel(SessionInfo info, ModelInfo model) {
        return info.model().orElse(new ModelRef(model.providerId(), model.id()));
    }

    private ModelInfo modelInfo() {
        return new ModelInfo(modelRef.model(), modelRef.provider(), List.of(),
                new ModelInfo.ModelLimits(modelContextLimit, modelOutputLimit),
                new ModelInfo.CostModel(Money.zero(), Money.zero(), Money.zero(), Money.zero()),
                new ModelInfo.ModelCapabilities(List.of(Modality.TEXT), List.of(Modality.TEXT)),
                Option.none(), Option.none());
    }

    private static String text(List<de.augmentia.oc.engine.core.contract.provider.ModelEvent> events) {
        StringBuilder text = new StringBuilder();
        for (var event : events) {
            if (event instanceof de.augmentia.oc.engine.core.contract.provider.ModelEvent.TextEnded ended) {
                text.append(ended.text());
            }
        }
        if (text.isEmpty()) {
            for (var event : events) {
                if (event instanceof de.augmentia.oc.engine.core.contract.provider.ModelEvent.TextDelta delta) {
                    text.append(delta.text());
                }
            }
        }
        return text.toString();
    }


    private ProcessRunner createProcessRunner(Path root) {
        if (!shellSandboxEnabled) {
            return new JdkProcessRunner();
        }
        SandboxMode mode = SandboxMode.fromString(shellSandboxMode);
        if (mode == SandboxMode.NONE || mode == SandboxMode.DANGER_FULL_ACCESS) {
            return new JdkProcessRunner();
        }
        java.util.List<Path> extra = new java.util.ArrayList<>();
        if (shellSandboxExtraWritable != null && shellSandboxExtraWritable.isPresent()) {
            String val = shellSandboxExtraWritable.get();
            if (val != null && !val.isBlank()) {
                for (String part : val.split(",")) {
                    String t = part.trim();
                    if (!t.isEmpty()) extra.add(Path.of(t));
                }
            }
        }
        java.util.List<String> allowlist = new java.util.ArrayList<>();
        if (shellSandboxEnvAllowlist != null && !shellSandboxEnvAllowlist.isBlank()) {
            for (String part : shellSandboxEnvAllowlist.split(",")) {
                String t = part.trim();
                if (!t.isEmpty()) allowlist.add(t);
            }
        }
        for (String k : java.util.List.of("AGENT", "OPENCODE", "AI_AGENT", "OPENCODE_SESSION_ID")) {
            if (!allowlist.contains(k)) allowlist.add(k);
        }
        int gid = shellSandboxGid >= 0 ? shellSandboxGid : shellSandboxUid;
        return new SandboxedProcessRunner(
                new JdkProcessRunner(), mode, root, extra,
                shellSandboxUid, gid, shellSandboxBwrap, allowlist);
    }

    /**
     * Discovers the optional decision-model integration. The
     * engine-addon-decision jar provides it; without the jar (native-core)
     * resilience stays heuristic-only.
     */
    private static de.augmentia.oc.engine.runtime.resilience.DecisionSupport discoverDecisionSupport() {
        for (de.augmentia.oc.engine.runtime.resilience.DecisionSupport support
                : de.augmentia.oc.engine.core.wiring.AddonLoader.load(
                        de.augmentia.oc.engine.runtime.resilience.DecisionSupport.class)) {
            if (support != null && support.enabled()) return support;
        }
        return null;
    }

    /**
     * Discovers the optional undo implementation. The engine-addon-undo jar
     * provides it; without the jar (native-core) no undo tools exist.
     */
    private static UndoSupport discoverUndoSupport() {
        for (UndoSupport support : de.augmentia.oc.engine.core.wiring.AddonLoader.load(
                UndoSupport.class)) {
            if (support != null && support.enabled()) return support;
        }
        return null;
    }

    private ToolSnapshot buildEphemeralBaseSnapshot(Path root) {
        ToolRegistry r = new ToolRegistry();
        java.util.Set<String> undoNames = undoSupport == null
                ? java.util.Set.of() : undoSupport.toolNames();
        for (ToolDefinition d : registry.list()) {
            if (!WORKSPACE_TOOL_NAMES.contains(d.effectiveName())
                    && !undoNames.contains(d.effectiveName())) {
                r.register(d);
            }
        }
        for (ToolDefinition d : workspaceToolDefinitions(root, false)) {
            r.register(d);
        }
        return r.snapshot(allowAll);
    }

    private java.util.List<ToolDefinition> workspaceToolDefinitions(Path root, boolean includeWorktree) {
        java.util.List<ToolDefinition> defs = new java.util.ArrayList<>();
        NioFileSystem nio = new NioFileSystem(root);
        de.augmentia.oc.engine.adapter.fs.CachedFileSystem fs =
                new de.augmentia.oc.engine.adapter.fs.CachedFileSystem(nio);
        FileAccess access = new FileAccess(fs, root, root);
        defs.add(ReadTool.definition(fs, access, permissionGate, toolOutput));
        defs.add(WriteTool.definition(fs, access, permissionGate));
        defs.add(EditTool.definition(fs, access, permissionGate));
        defs.add(DeleteTool.definition(fs, access, permissionGate));
        defs.add(PatchTool.definition(fs, access, permissionGate));
        defs.add(GlobTool.definition(fs, access, permissionGate));
        defs.add(GrepTool.definition(fs, access, permissionGate, toolOutput));
        ProcessRunner processRunner = createProcessRunner(root);
        defs.add(ShellTool.definition(processRunner, root, root, null,
                permissionGate, processRegistry));
        if (includeWorktree && (config == null || config.worktreeEnabled())
                && addWorktreeToolDefinitions(defs, processRunner, root)) {
        }
        return defs;
    }

    private void registerWebToolsIfAvailable(ToolRegistry registry, String firecrawlKey, String firecrawlEndpoint) {
        try {
            Class<?> firecrawlClass = Class.forName("de.augmentia.oc.engine.runtime.tool.web.FirecrawlTool");
            Class<?> webFetchClass = Class.forName("de.augmentia.oc.engine.runtime.tool.web.WebFetchTool");
            Class<?> secureRestClass = Class.forName("de.augmentia.oc.engine.runtime.tool.web.SecureRestTool");
            Class<?> transportClass = Class.forName("de.augmentia.oc.engine.core.port.world.HttpTransport");
            Class<?> jdkTransportClass = Class.forName("de.augmentia.oc.engine.adapter.net.JdkHttpTransport");

            Object transport = jdkTransportClass.getDeclaredConstructor().newInstance();
            Object firecrawl = firecrawlClass.getConstructor(transportClass, String.class, String.class)
                    .newInstance(transport, firecrawlKey, firecrawlEndpoint);
            Object firecrawlDefinition = firecrawlClass.getMethod("definition", firecrawlClass).invoke(null, firecrawl);
            registry.register((de.augmentia.oc.engine.core.contract.tool.ToolDefinition) firecrawlDefinition);

            Object transport2 = jdkTransportClass.getDeclaredConstructor().newInstance();
            Object webFetch = webFetchClass.getConstructor(transportClass).newInstance(transport2);
            Object webFetchDefinition = webFetchClass.getMethod("definition", webFetchClass).invoke(null, webFetch);
            registry.register((de.augmentia.oc.engine.core.contract.tool.ToolDefinition) webFetchDefinition);

            Object transport3 = jdkTransportClass.getDeclaredConstructor().newInstance();
            Object secureRest = secureRestClass.getConstructor(transportClass).newInstance(transport3);
            Object secureRestDefinition = secureRestClass.getMethod("definition", secureRestClass).invoke(null, secureRest);
            registry.register((de.augmentia.oc.engine.core.contract.tool.ToolDefinition) secureRestDefinition);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            LOG.debugf("Web addon not available: %s", ignored);
        }
    }

    private boolean registerWorktreeToolsIfAvailable(ToolRegistry registry, ProcessRunner processRunner,
                                                   java.nio.file.Path workspacePath) {
        try {
            Class<?> worktreeClass = Class.forName("de.augmentia.oc.engine.runtime.tool.meta.WorktreeTool");
            java.lang.reflect.Method available = worktreeClass.getMethod("available", ProcessRunner.class, java.nio.file.Path.class);
            Object isAvailable = available.invoke(null, processRunner, workspacePath);
            if (!Boolean.TRUE.equals(isAvailable)) return false;

            Object worktree = worktreeClass.getConstructor(ProcessRunner.class, java.nio.file.Path.class)
                    .newInstance(processRunner, workspacePath);
            java.lang.reflect.Method create = worktreeClass.getMethod("create", worktreeClass);
            java.lang.reflect.Method list = worktreeClass.getMethod("list", worktreeClass);
            java.lang.reflect.Method remove = worktreeClass.getMethod("remove", worktreeClass);

            registry.register((de.augmentia.oc.engine.core.contract.tool.ToolDefinition) create.invoke(null, worktree));
            registry.register((de.augmentia.oc.engine.core.contract.tool.ToolDefinition) list.invoke(null, worktree));
            registry.register((de.augmentia.oc.engine.core.contract.tool.ToolDefinition) remove.invoke(null, worktree));
            return true;
        } catch (ReflectiveOperationException | LinkageError ignored) {
            LOG.debugf("Worktree addon not available: %s", ignored);
            return false;
        }
    }

    private boolean addWorktreeToolDefinitions(java.util.List<de.augmentia.oc.engine.core.contract.tool.ToolDefinition> defs,
                                             ProcessRunner processRunner, java.nio.file.Path root) {
        try {
            Class<?> worktreeClass = Class.forName("de.augmentia.oc.engine.runtime.tool.meta.WorktreeTool");
            java.lang.reflect.Method available = worktreeClass.getMethod("available", ProcessRunner.class, java.nio.file.Path.class);
            Object isAvailable = available.invoke(null, processRunner, root);
            if (!Boolean.TRUE.equals(isAvailable)) return false;

            Object worktree = worktreeClass.getConstructor(ProcessRunner.class, java.nio.file.Path.class)
                    .newInstance(processRunner, root);
            java.lang.reflect.Method create = worktreeClass.getMethod("create", worktreeClass);
            java.lang.reflect.Method list = worktreeClass.getMethod("list", worktreeClass);
            java.lang.reflect.Method remove = worktreeClass.getMethod("remove", worktreeClass);

            defs.add((de.augmentia.oc.engine.core.contract.tool.ToolDefinition) create.invoke(null, worktree));
            defs.add((de.augmentia.oc.engine.core.contract.tool.ToolDefinition) list.invoke(null, worktree));
            defs.add((de.augmentia.oc.engine.core.contract.tool.ToolDefinition) remove.invoke(null, worktree));
            return true;
        } catch (ReflectiveOperationException | LinkageError ignored) {
            LOG.debugf("Worktree addon not available: %s", ignored);
            return false;
        }
    }

    private void publishShellLifecycle(ProcessRegistry.Snapshot snapshot, boolean started) {
        if (snapshot == null || snapshot.session() == null) return;
        try {
            de.augmentia.oc.engine.core.model.SessionId sessionId = snapshot.session();
            ShellInfo shell = new ShellInfo(snapshot.id(), snapshot.command(),
                    snapshot.state().name().toLowerCase(), snapshot.exit());
            SessionEvent event = started
                    ? new SessionEvent.ShellStarted(sessionId, shell)
                    : new SessionEvent.ShellEnded(sessionId, shell, snapshot.stdout());
            Seq seq = journal.append(new EventDraft(sessionId.value(), 1, event));
            String json = Json.encode(JsonValue.of(Map.of(
                    "seq", JsonValue.of(seq.value()),
                    "type", JsonValue.of(event.getClass().getSimpleName()),
                    "version", JsonValue.of(1),
                    "data", codec.encode(event),
                    "created", JsonValue.of(java.time.Instant.now().toString()))));
            eventBus.publishLive(sessionId.value(), json);
        } catch (RuntimeException e) {
            LOG.debugf("shell lifecycle publish failed: %s", e);
        }
    }

    static java.util.List<String> splitCsv(String value) {
        if (value == null || value.isBlank()) return java.util.List.of();
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String part : value.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isBlank()) out.add(trimmed);
        }
        return java.util.List.copyOf(out);
    }

    static void deleteDirectoryRecursively(Path root) {
        if (root == null || !java.nio.file.Files.exists(root)) return;
        try {
            java.nio.file.Files.walkFileTree(root,
                    new java.nio.file.SimpleFileVisitor<>() {
                        @Override
                        public java.nio.file.FileVisitResult visitFile(Path file,
                                java.nio.file.attribute.BasicFileAttributes attrs) throws java.io.IOException {
                            java.nio.file.Files.deleteIfExists(file);
                            return java.nio.file.FileVisitResult.CONTINUE;
                        }

                        @Override
                        public java.nio.file.FileVisitResult postVisitDirectory(Path dir, java.io.IOException exc) throws java.io.IOException {
                            if (exc != null) throw exc;
                            if (!dir.equals(root)) java.nio.file.Files.deleteIfExists(dir);
                            return java.nio.file.FileVisitResult.CONTINUE;
                        }
                    });
            java.nio.file.Files.deleteIfExists(root);
        } catch (java.io.IOException e) {
            throw new RuntimeException("cannot delete directory: " + root, e);
        }
    }

    private ToolSnapshot filterToolSnapshot(ToolSnapshot global, EngineConfig.AgentConfig agentConfig) {
        if (global == null) return ToolSnapshot.empty();
        if (agentConfig == null) return global;
        List<String> allow = agentConfig.toolAllow();
        List<String> deny = new ArrayList<>(agentConfig.toolDeny() == null ? List.of() : agentConfig.toolDeny());
        List<String> mcpServers = agentConfig.mcpServers();

        // An agent with skills disabled must not reach the skill tools, even if
        // its tool allow list contains "*".
        EngineConfig.AgentSkillsConfig agentSkills = agentCatalogue == null ? null : agentCatalogue.agentSkills(agentConfig.name());
        boolean skillsEnabled = agentSkills == null || agentSkills.enabled();
        if (!skillsEnabled) {
            if (!deny.contains("skill")) deny.add("skill");
            if (!deny.contains("skill_list")) deny.add("skill_list");
        }

        java.util.Set<String> allowedNames = new java.util.LinkedHashSet<>();
        for (ToolDefinition def : global.list()) {
            String name = def.effectiveName();
            if (SubmitResult.TOOL_NAME.equals(name)) {
                allowedNames.add(name);
                continue;
            }
            if (!allowed(name, allow)) continue;
            if (denied(name, deny)) continue;
            if (def.options().namespace().isPresent() && !mcpAllowed(name, mcpServers)) continue;
            allowedNames.add(name);
        }

        Map<ToolName, ToolDefinition> filtered = new java.util.LinkedHashMap<>();
        for (ToolDefinition def : global.list()) {
            if (allowedNames.contains(def.effectiveName())) {
                filtered.put(def.name(), def);
            }
        }
        return new ToolSnapshot(filtered);
    }

    private static boolean allowed(String name, List<String> allow) {
        if (allow == null || allow.isEmpty()) return false;
        for (String a : allow) {
            if ("*".equals(a) || a.equalsIgnoreCase(name)) return true;
        }
        return false;
    }

    private static boolean denied(String name, List<String> deny) {
        if (deny == null) return false;
        for (String d : deny) {
            if ("*".equals(d) || d.equalsIgnoreCase(name)) return true;
        }
        return false;
    }

    private static boolean mcpAllowed(String name, List<String> servers) {
        if (servers == null || servers.isEmpty()) return false;
        if (servers.contains("*")) return true;
        int idx = name.indexOf('_');
        if (idx < 0) return false;
        String server = name.substring(0, idx);
        return servers.stream().anyMatch(s -> s.equalsIgnoreCase(server));
    }


    private static Hooks noopHooks() {
        return new Hooks() {
            @Override
            public ToolCall beforeToolCall(ToolContext context, ToolCall call) {
                return call;
            }

            @Override
            public ToolResult afterToolCall(ToolContext context, ToolResult result) {
                return result;
            }
        };
    }

    /**
     * Explicit outcome of a prompt/turn. Clients can distinguish "no turn
     * happened" from a model refusal, a technical failure and a cancellation
     * without parsing a finish string.
     */
    public sealed interface TurnOutcome permits TurnOutcome.Completed, TurnOutcome.Busy,
            TurnOutcome.Refused, TurnOutcome.Failed, TurnOutcome.Terminated, TurnOutcome.Cancelled,
            TurnOutcome.Paused {

        record Completed(String finish, long inputTokens, long outputTokens, String text,
                         Option<JsonValue> structured) implements TurnOutcome {}

        record Busy(String message) implements TurnOutcome {}

        record Refused(String reason, String detail) implements TurnOutcome {}

        record Failed(SessionError error, boolean retryable) implements TurnOutcome {}

        record Terminated(InterruptReason reason) implements TurnOutcome {}

        record Cancelled() implements TurnOutcome {}

        record Paused(String approvalId, String approvalUrl, String message) implements TurnOutcome {
            public Paused {
                if (approvalId == null || approvalId.isBlank()) throw new IllegalArgumentException("approvalId must not be blank");
                if (approvalUrl == null) approvalUrl = "";
                if (message == null) message = "approval pending";
            }
        }
    }

    public record PromptResult(TurnOutcome outcome, String finish, long inputTokens,
                               long outputTokens, String text, Option<JsonValue> structured) {
        public PromptResult {
            if (structured == null) structured = Option.none();
            if (outcome == null) {
                outcome = new TurnOutcome.Completed(finish, inputTokens, outputTokens, text, structured);
            }
        }

        public PromptResult(String finish, long inputTokens, long outputTokens, String text,
                            Option<JsonValue> structured) {
            this(new TurnOutcome.Completed(finish, inputTokens, outputTokens, text,
                    structured == null ? Option.none() : structured),
                    finish, inputTokens, outputTokens, text, structured);
        }

        public PromptResult(String finish, long inputTokens, long outputTokens, String text) {
            this(finish, inputTokens, outputTokens, text, Option.none());
        }

        public static PromptResult busy(String message) {
            return new PromptResult(new TurnOutcome.Busy(message), "BUSY", 0, 0, "",
                    Option.none());
        }

        public static PromptResult failed(SessionError error, boolean retryable) {
            return new PromptResult(new TurnOutcome.Failed(error, retryable), "FAILED", 0, 0, "",
                    Option.none());
        }

        public static PromptResult cancelled() {
            return new PromptResult(new TurnOutcome.Cancelled(), "CANCELLED", 0, 0, "",
                    Option.none());
        }

        public boolean completed() {
            return outcome instanceof TurnOutcome.Completed;
        }
    }

    public record ConfigDto(String provider, String model, String workspace) {}

    public record ModelDto(String provider, String model, int context, int output) {}
}
