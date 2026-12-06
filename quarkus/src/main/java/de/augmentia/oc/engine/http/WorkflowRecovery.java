package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.http.spi.WorkflowLifecycle;
import de.augmentia.qoc.workflowrunner.runner.JournalWorkflowEventSink;
import de.augmentia.qoc.workflowrunner.runner.WorkflowExecutor;
import de.augmentia.qoc.workflowrunner.runner.WorkflowRunJournal;
import de.augmentia.qoc.workflowrunner.runner.WorkflowRunSnapshot;
import de.augmentia.qoc.workflowrunner.store.AgentStorePort;
import de.augmentia.qoc.workflowrunner.store.WorkflowDefinitionStore;

import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * Resumes workflow runs that were interrupted by a process restart.
 *
 * <p>This is deliberately separate from {@code QocEngine.recover()}: the
 * engine skips workflow sessions, because resuming them requires the workflow
 * definition and the replayed {@code WorkflowContext}, not a generic
 * "server restarted" prompt.</p>
 */
@ApplicationScoped
public class WorkflowRecovery implements WorkflowLifecycle {

    private static final Logger LOG = Logger.getLogger(WorkflowRecovery.class);

    @Inject
    Instance<Engine> engine;

    @Inject
    DatabaseMigration migration;

    @Inject
    WorkflowDefinitionStore store;

    @Inject
    AgentStorePort agentStore;

    @Inject
    NodeTypeCatalogService nodeTypeCatalogService;

    @Inject
    EngineConfig engineConfig;

    @ConfigProperty(name = "engine.workflow.recovery.enabled", defaultValue = "true")
    boolean enabled;

    @ConfigProperty(name = "engine.context.default-task", defaultValue = "start")
    String contextDefaultTask;

    @ConfigProperty(name = "engine.storage", defaultValue = "postgres")
    String engineStorage;

    @ConfigProperty(name = "engine.factory.data-dir", defaultValue = "./qoc-config")
    String factoryDataDir;

    @ConfigProperty(name = "engine.workflow.max-resume-attempts", defaultValue = "10")
    int maxResumeAttempts;

    void onStart(@Observes StartupEvent event) {
        installNodeRegistry();
        boolean memoryMode = "memory".equalsIgnoreCase(engineStorage);
        boolean fileMode = "file".equalsIgnoreCase(engineStorage);
        // In-memory/file mode: no database, no migration, no journal recovery.
        // But still import QOC agents (config + Markdown) into the agent store
        // so file-based agent definitions are available.
        if (memoryMode || fileMode) {
            importQocAgents();
            importFileWorkflows();
            return;
        }
        if (!enabled) {
            return;
        }
        // Workflow tables are part of the same schema; make sure they exist
        // before scanning the journal for interrupted runs.
        try {
            migration.migrate();
        } catch (RuntimeException e) {
            LOG.warnf("Workflow recovery skipped: migration failed: %s", e.getMessage());
            return;
        }
        // SSOT: import QOC agents (config + Markdown) into the unified agent store.
        importQocAgents();
        // SSOT: import workflow definitions from files (wf-data/) if not already in DB.
        // File-first: files are seed data; DB takes precedence for existing entries.
        importFileWorkflows();
        Thread.startVirtualThread(this::recover);
    }

    /**
     * Installs the node registry used by {@code GraphCompiler} for node-type
     * validation. Resolution follows the factory fallback chain (explicit path →
     * {@code factory-data/registries} → classpath → none). When no registry is
     * reachable the compiler keeps its built-in node types.
     */
    private void installNodeRegistry() {
        try {
            var catalog = nodeTypeCatalogService.current();
            de.augmentia.qoc.workflowrunner.validation.GraphCompiler.useNodeCatalog(catalog);
            if (catalog.size() > 0) {
                LOG.infof("Node catalog loaded: %d node types (aliases: %d)",
                        catalog.size(), catalog.aliasMap().size());
            } else {
                LOG.debug("No node catalog configured; using built-in node types");
            }
        } catch (RuntimeException e) {
            // A broken catalog must not prevent startup; the built-in node
            // types keep the engine operational.
            LOG.warnf("Node catalog not installed: %s", e.getMessage());
        }
    }

    @Override
    public void importAgents() {
        importQocAgents();
    }

    public void importQocAgents() {
        if (agentStore == null || engineConfig == null) return;
        int imported = 0;
        // qoc-config is the source of truth for factory agents. In development
        // the agent store keeps old rows forever, so editing a prompt in
        // qoc-config/agents had no effect until the row was deleted manually.
        // The flag makes file definitions authoritative; production keeps the
        // historical missing-only behaviour unless explicitly enabled.
        boolean overwrite = Boolean.parseBoolean(
                System.getProperty("engine.agent.import-overwrite",
                        System.getenv().getOrDefault("ENGINE_AGENT_IMPORT_OVERWRITE", "false")));
        try {
            // 0. Baseline agents (build, plan) are defined in code and must always
            //    be available and non-editable. Imported first so editable
            //    Markdown/config files cannot override them.
            if (engineConfig != null) {
                for (EngineConfig.AgentConfig cfg : engineConfig.baselineAgents()) {
                    if (agentStore.get(cfg.name().toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9-]", "-")) == null) {
                        de.augmentia.qoc.workflowrunner.model.WorkflowDefinition.Agent converted =
                                QocAgentConverter.fromQoc(cfg);
                        if (converted != null) {
                            agentStore.save(converted.id(), converted);
                            imported++;
                        }
                    }
                }
            }
            // 1. JSON agent profiles from qoc-config/agents/ (external directory)
            try {
                java.nio.file.Path agentsDir = java.nio.file.Path.of(
                        factoryDataDir == null || factoryDataDir.isBlank() ? "./qoc-config" : factoryDataDir.trim(),
                        "agents");
                if (java.nio.file.Files.isDirectory(agentsDir)) {
                    try (var stream = java.nio.file.Files.list(agentsDir)) {
                        stream.filter(f -> f.toString().endsWith(".json"))
                                .filter(f -> {
                                    String fileName = f.getFileName().toString();
                                    // build/plan use the settings.json shape and are
                                    // loaded as baseline agents via EngineConfig.
                                    return !"build.json".equals(fileName) && !"plan.json".equals(fileName);
                                })
                                .forEach(f -> {
                                    try {
                                        String json = java.nio.file.Files.readString(f);
                                        com.fasterxml.jackson.databind.ObjectMapper mapper =
                                                new com.fasterxml.jackson.databind.ObjectMapper();
                                        de.augmentia.qoc.workflowrunner.model.WorkflowDefinition.Agent agent =
                                                mapper.readValue(json, de.augmentia.qoc.workflowrunner.model.WorkflowDefinition.Agent.class);
                                        if (agent != null && agent.id() != null && !agent.id().isBlank()) {
                                            // Overwrite mode keeps qoc-config authoritative;
                                            // the default preserves the historical DB-first rule.
                                            if (overwrite || agentStore.get(agent.id()) == null) {
                                                agentStore.save(agent.id(), agent);
                                            }
                                        }
                                    } catch (Exception e) {
                                        LOG.warnf("agent file import failed for %s: %s", f, e.getMessage());
                                    }
                                });
                    } catch (java.io.IOException e) {
                        LOG.warnf("cannot list agent directory %s: %s", agentsDir, e.getMessage());
                    }
                }
            } catch (RuntimeException e) {
                LOG.warnf("agent directory import failed: %s", e.getMessage());
            }
            // 2. Config agents (settings.json / application.properties)
            for (EngineConfig.AgentConfig cfg : engineConfig.agents()) {
                if (agentStore.get(cfg.name().toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9-]", "-")) == null) {
                    de.augmentia.qoc.workflowrunner.model.WorkflowDefinition.Agent converted =
                            QocAgentConverter.fromQoc(cfg);
                    if (converted != null) {
                        agentStore.save(converted.id(), converted);
                        imported++;
                    }
                }
            }
            // 2. Markdown agents (global)
            for (EngineConfig.AgentConfig cfg : AgentMarkdownLoader.loadDirectory(AgentMarkdownLoader.globalAgentDir())) {
                if (agentStore.get(cfg.name().toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9-]", "-")) == null) {
                    de.augmentia.qoc.workflowrunner.model.WorkflowDefinition.Agent converted =
                            QocAgentConverter.fromQoc(cfg);
                    if (converted != null) {
                        agentStore.save(converted.id(), converted);
                        imported++;
                    }
                }
            }
            // 3. Markdown agents (project-level, only if workspace settings enabled)
            if (engineConfig.workspaceSettingsEnabled()) {
                try {
                    java.nio.file.Path ws = java.nio.file.Path.of(engineConfig.workspace());
                    for (java.nio.file.Path dir : AgentMarkdownLoader.projectAgentDirs(ws)) {
                        for (EngineConfig.AgentConfig cfg : AgentMarkdownLoader.loadDirectory(dir)) {
                            if (agentStore.get(cfg.name().toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9-]", "-")) == null) {
                                de.augmentia.qoc.workflowrunner.model.WorkflowDefinition.Agent converted =
                                        QocAgentConverter.fromQoc(cfg);
                                if (converted != null) {
                                    agentStore.save(converted.id(), converted);
                                    imported++;
                                }
                            }
                        }
                    }
                } catch (RuntimeException e) {
                    LOG.warnf("project agent import failed: %s", e.getMessage());
                }
            }
            LOG.infof("Imported %d QOC agents into unified agent store", imported);
        } catch (RuntimeException e) {
            LOG.warnf("QOC agent import failed: %s", e.getMessage());
        }
    }

    public void importFileWorkflows() {
        if (store == null) return;
        int imported = 0;
        // qoc-config/workflows is the source of truth for factory workflow
        // definitions. Overwrite mode makes edits visible on restart instead
        // of silently keeping the first-imported DB row forever.
        boolean overwrite = Boolean.parseBoolean(
                System.getProperty("engine.workflow.import-overwrite",
                        System.getenv().getOrDefault("ENGINE_WORKFLOW_IMPORT_OVERWRITE", "false")));
        try {
            java.nio.file.Path dir = java.nio.file.Path.of(factoryDataDir == null || factoryDataDir.isBlank()
                    ? "./qoc-config" : factoryDataDir.trim());
            if (!java.nio.file.Files.isDirectory(dir)) return;
            // Scan both root and workflows/ subdirectory
            java.util.List<java.nio.file.Path> scanDirs = new java.util.ArrayList<>();
            scanDirs.add(dir);
            java.nio.file.Path wfSub = dir.resolve("workflows");
            if (java.nio.file.Files.isDirectory(wfSub)) scanDirs.add(wfSub);
            for (java.nio.file.Path scanDir : scanDirs) {
            try (var stream = java.nio.file.Files.list(scanDir)) {
                stream.filter(f -> f.toString().endsWith(".json"))
                        .forEach(f -> {
                            try {
                                String id = f.getFileName().toString().replace(".json", "");
                                if (!overwrite && store.get(id) != null) return; // DB takes precedence
                                String json = java.nio.file.Files.readString(f);
                                de.augmentia.qoc.workflowrunner.model.WorkflowDefinition def =
                                        de.augmentia.qoc.workflowrunner.store.WorkflowJson.read(json);
                                if (def != null) {
                                    try {
                                        store.save(def.id(), def);
                                    } catch (RuntimeException e) {
                                        LOG.warnf("workflow save failed for %s: %s", id, e.getMessage());
                                    }
                                }
                            } catch (RuntimeException e) {
                                LOG.warnf("workflow file import failed for %s: %s", f, e.getMessage());
                            } catch (java.io.IOException e) {
                                LOG.warnf("workflow file read failed for %s: %s", f, e.getMessage());
                            }
                        });
            }
            }
            LOG.infof("Imported workflow definitions from %s (incl. workflows/)", dir);
        } catch (RuntimeException e) {
            LOG.warnf("workflow file import failed: %s", e.getMessage());
        } catch (java.io.IOException e) {
            LOG.warnf("workflow file import failed: %s", e.getMessage());
        }
    }

    private void recover() {
        try {
            Engine engineInstance = engine.get();
            WorkflowExecutor executor = new WorkflowExecutor(
                    engineInstance.qocEngine(), store, engineInstance.mcp().manager(), agentStore,
                    engineInstance.qocEngine().workflowNodeMaxRepetitions(), contextDefaultTask,
                    null, null, nodeTypeCatalogService.current());
            WorkflowRunJournal journal = new WorkflowRunJournal(engineInstance.qocEngine());
            java.util.List<WorkflowRunSnapshot> runs = journal.scan(200);
            java.util.Map<String, WorkflowRunSnapshot> byId = new java.util.HashMap<>();
            for (WorkflowRunSnapshot run : runs) {
                byId.put(run.runId(), run);
            }
            for (WorkflowRunSnapshot run : runs) {
                if (!run.resumable() || run.active()) continue;
                // Only resume runs that were interrupted while executing.
                // PAUSED means a HITL gate is waiting for a human decision;
                // auto-resuming it would bypass the gate (and simply pause
                // again because no decision is available).
                if (!"RUNNING".equalsIgnoreCase(run.status())) {
                    continue;
                }
                // A terminated parent must not have its children resumed after
                // a restart. Mark them terminal as well; ignore failures.
                if (hasTerminatedAncestor(run, byId, journal)) {
                    LOG.infof("Workflow run %s has a terminated ancestor; marking TERMINATED",
                            run.runId());
                    markTerminated(engineInstance, run);
                    continue;
                }
                if (run.resumeCount() >= Math.max(1, maxResumeAttempts)) {
                    LOG.warnf("Workflow run %s reached the resume limit (%d); marking failed",
                            run.runId(), maxResumeAttempts);
                    markFailed(engineInstance, run, "workflow resume attempts exhausted");
                    continue;
                }
                try {
                    LOG.infof("Auto-resuming workflow run %s at node %s",
                            run.runId(), run.currentNodeId());
                    executor.resume(run.runId());
                } catch (RuntimeException e) {
                    LOG.warnf("Workflow run %s could not be resumed: %s", run.runId(), e.getMessage());
                }
            }
        } catch (RuntimeException e) {
            LOG.warnf("Workflow recovery scan failed: %s", e.getMessage());
        }
    }

    /** Walks the durable parent chain; a terminated ancestor blocks recovery. */
    private boolean hasTerminatedAncestor(WorkflowRunSnapshot run,
                                          java.util.Map<String, WorkflowRunSnapshot> byId,
                                          WorkflowRunJournal journal) {
        String parent = run.parentRunId();
        int guard = 0;
        while (parent != null && !parent.isBlank() && guard++ < 32) {
            WorkflowRunSnapshot ancestor = byId.get(parent);
            if (ancestor == null) {
                ancestor = journal.load(parent).orElse(null);
            }
            if (ancestor == null) return false;
            if ("TERMINATED".equalsIgnoreCase(ancestor.status())) return true;
            parent = ancestor.parentRunId();
        }
        return false;
    }

    private void markFailed(Engine engineInstance, WorkflowRunSnapshot run, String message) {
        try {
            SessionId session = SessionId.parse(run.runId());
            new JournalWorkflowEventSink(
                    engineInstance.qocEngine().stores().journal(),
                    session, run.runId(), engineInstance.qocEngine().clock())
                    .runFailed(new de.augmentia.oc.engine.core.model.SessionError.Unknown(
                            "workflow-recovery", message));
        } catch (RuntimeException e) {
            LOG.debugf("Could not mark run %s as FAILED: %s", run.runId(), e.getMessage());
        }
    }

    /** Best-effort durable terminal marker for a skipped child run. */
    private void markTerminated(Engine engineInstance, WorkflowRunSnapshot run) {
        try {
            SessionId session = SessionId.parse(run.runId());
            new JournalWorkflowEventSink(
                    engineInstance.qocEngine().stores().journal(),
                    session, run.runId(), engineInstance.qocEngine().clock())
                    .runFinished("TERMINATED");
        } catch (RuntimeException e) {
            LOG.debugf("Could not mark run %s as TERMINATED: %s", run.runId(), e.getMessage());
        }
    }
}
