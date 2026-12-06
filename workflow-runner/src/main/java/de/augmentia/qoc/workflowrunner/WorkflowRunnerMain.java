package de.augmentia.qoc.workflowrunner;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import de.augmentia.oc.engine.adapter.StorageFactory;
import de.augmentia.oc.engine.adapter.memory.RuntimeState;

import de.augmentia.oc.engine.adapter.time.SystemClock;
import de.augmentia.oc.engine.core.wiring.StorageConfig;
import de.augmentia.oc.engine.core.wiring.StorageKind;
import de.augmentia.oc.engine.core.wiring.Stores;
import de.augmentia.oc.engine.runtime.QocEngine;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.runner.WorkflowExecution;
import de.augmentia.qoc.workflowrunner.runner.WorkflowExecutor;
import de.augmentia.qoc.workflowrunner.store.CheckpointStore;
import de.augmentia.qoc.workflowrunner.store.AgentStore;
import de.augmentia.qoc.workflowrunner.store.WorkflowStore;
import de.augmentia.qoc.workflowrunner.validation.GraphCompiler;
import de.augmentia.qoc.workflowrunner.validation.GraphSemanticsValidator;
import de.augmentia.qoc.workflowrunner.generate.GenerateConfig;
import de.augmentia.qoc.workflowrunner.generate.WorkflowGenerator;
import de.augmentia.qoc.workflowrunner.store.WorkflowJson;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

/**
 * Standalone HTTP server for workflow execution using ReactFlow format.
 *
 * <p>Endpoints:
 * <ul>
 *   <li>GET  /health — health check</li>
 *   <li>GET  /workflows — list workflow IDs</li>
 *   <li>GET  /workflows/:id — get workflow definition</li>
 *   <li>POST /workflows — create new workflow</li>
 *   <li>PUT  /workflows/:id — save workflow definition</li>
 *   <li>DELETE /workflows/:id — delete workflow</li>
 *   <li>POST /workflows/validate — validate workflow definition</li>
 *   <li>GET  /workflows/:id/versions — list versions</li>
 *   <li>POST /workflows/run — run a workflow</li>
 * </ul>
 * </p>
 */
public final class WorkflowRunnerMain {

    private static final Logger LOG = Logger.getLogger(WorkflowRunnerMain.class.getName());
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int PORT = 8097;
    private static final int MAX_BODY_BYTES = 2 * 1024 * 1024;

    public static void main(String[] args) throws Exception {
        String storageDir = args.length > 0 ? args[0] : "./wf-data";
        Path dataDir = Paths.get(storageDir).toAbsolutePath().normalize();

        LOG.info("Workflow storage: " + dataDir);

        // Create QocEngine (in-memory)
        StorageConfig config = new StorageConfig(StorageKind.MEMORY);
        RuntimeState memory = new RuntimeState();
        Stores stores = StorageFactory.create(config, memory, null,
                new SystemClock(), new de.augmentia.oc.engine.adapter.fs.NioFileSystem(Path.of(".")));
        QocEngine engine = QocEngine.create(stores, config, new SystemClock(), false);
        engine.setWorkflowMaxSteps(100);
        engine.setPreflightContext(new de.augmentia.oc.engine.runtime.resilience.PreflightChecker.PreflightContext(
                null,
                System.getenv().getOrDefault("OPENAI_API_KEY", "demo-key"),
                () -> true,
                Path.of(".").toAbsolutePath().normalize()));

        WorkflowStore store = new WorkflowStore(storageDir);
        AgentStore agentStore = new AgentStore(Paths.get(storageDir));
        CheckpointStore checkpoints = new CheckpointStore(Paths.get(storageDir));

        // Node types are data. Load the merged descriptor catalog once at
        // startup; validation and dispatch use the same snapshot.
        de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalog loadedCatalog;
        try {
            loadedCatalog = de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalogLoader.load();
        } catch (RuntimeException e) {
            LOG.warning("Node catalog not available: " + e.getMessage());
            loadedCatalog = de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalog.empty();
        }
        final de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalog nodeCatalog = loadedCatalog;
        GraphCompiler.useNodeCatalog(nodeCatalog);

        // This is a development/embedded server. Never expose it on all
        // interfaces by default; operators must opt in explicitly.
        String bindHost = System.getenv().getOrDefault("QOC_RUNNER_HOST", "127.0.0.1");
        HttpServer server = HttpServer.create(new InetSocketAddress(bindHost, PORT), 0);

        // Health
        server.createContext("/health", ex -> {
            sendJson(ex, 200, Map.of("status", "ok"));
        });

        // Agents
        server.createContext("/agents", ex -> {
            String method = ex.getRequestMethod();
            String path = ex.getRequestURI().getPath();

            if ("GET".equals(method) && "/agents".equals(path)) {
                sendJson(ex, 200, Map.of("agents", agentStore.listAll()));
            } else if ("POST".equals(method) && "/agents".equals(path)) {
                String body = readBody(ex);
                WorkflowDefinition.Agent agent = MAPPER.readValue(body, WorkflowDefinition.Agent.class);
                String id = agent.id();
                if (id == null || id.isBlank()) id = agent.name().toLowerCase().replaceAll("[^a-z0-9-]", "-");
                if (id.isBlank()) id = "agent-" + System.currentTimeMillis();
                agentStore.save(id, agent);
                sendJson(ex, 201, agentStore.get(id));
            } else if (path.startsWith("/agents/")) {
                String id = path.substring("/agents/".length()).split("/")[0];
                if ("GET".equals(method)) {
                    WorkflowDefinition.Agent a = agentStore.get(id);
                    if (a == null) sendJson(ex, 404, Map.of("error", "not found"));
                    else sendJson(ex, 200, a);
                } else if ("PUT".equals(method)) {
                    String body = readBody(ex);
                    WorkflowDefinition.Agent agent = MAPPER.readValue(body, WorkflowDefinition.Agent.class);
                    agentStore.save(id, agent);
                    sendJson(ex, 200, agentStore.get(id));
                } else if ("DELETE".equals(method)) {
                    boolean deleted = agentStore.delete(id);
                    sendJson(ex, deleted ? 200 : 404, Map.of("deleted", deleted));
                } else {
                    sendJson(ex, 405, Map.of("error", "method not allowed"));
                }
            } else {
                sendJson(ex, 404, Map.of("error", "not found"));
            }
        });

        // List workflows
        server.createContext("/workflows", ex -> {
            String method = ex.getRequestMethod();
            String path = ex.getRequestURI().getPath();

            if ("GET".equals(method) && "/workflows".equals(path)) {
                sendJson(ex, 200, Map.of("workflows", store.list()));
            } else if ("POST".equals(method) && "/workflows".equals(path)) {
                // Create
                String body = readBody(ex);
                Map<String, Object> req = MAPPER.readValue(body, Map.class);
                String name = (String) req.getOrDefault("name", "Untitled");
                WorkflowDefinition def = store.create(name);
                sendJson(ex, 201, def);
            } else if (path.startsWith("/workflows/")) {
                String id = path.substring("/workflows/".length()).split("/")[0];
                if ("GET".equals(method)) {
                    WorkflowDefinition def = store.get(id);
                    if (def == null) sendJson(ex, 404, Map.of("error", "not found"));
                    else sendJson(ex, 200, def);
                } else if ("PUT".equals(method)) {
                    String body = readBody(ex);
                    WorkflowDefinition def = MAPPER.readValue(body, WorkflowDefinition.class);
                    store.save(id, def);
                    sendJson(ex, 200, def);
                } else if ("DELETE".equals(method)) {
                    boolean deleted = store.delete(id);
                    sendJson(ex, deleted ? 200 : 404, Map.of("deleted", deleted));
                } else {
                    sendJson(ex, 405, Map.of("error", "method not allowed"));
                }
            } else {
                sendJson(ex, 404, Map.of("error", "not found"));
            }
        });

        // Validate
        server.createContext("/workflows/validate", ex -> {
            String body = readBody(ex);
            WorkflowDefinition def = MAPPER.readValue(body, WorkflowDefinition.class);
            var result = GraphCompiler.validateForExecution(def, java.util.Set.of(), nodeCatalog);
            java.util.List<String> sem = GraphSemanticsValidator.validate(def, nodeCatalog.registry());
            java.util.List<String> semErrors = new java.util.ArrayList<>();
            java.util.List<String> semWarnings = new java.util.ArrayList<>();
            for (String s : sem) {
                if (s.startsWith("WARN:")) semWarnings.add(s.substring(5).trim());
                else semErrors.add(s);
            }
            boolean valid = result.valid() && semErrors.isEmpty();
            java.util.List<String> allErrors = new java.util.ArrayList<>(result.errors());
            allErrors.addAll(semErrors);
            sendJson(ex, 200, Map.of("valid", valid, "errors", allErrors, "warnings", semWarnings,
                    "summary", valid ? def.name() + " (" + def.nodes().size() + " nodes, semantics ok)" : ""));
        });

        // Versions
        server.createContext("/workflows/versions", ex -> {
            sendJson(ex, 404, Map.of("error", "use /workflows/{id}/versions"));
        });

        // Run
        server.createContext("/workflows/run", ex -> {
            String body = readBody(ex);
            Map<String, Object> req = MAPPER.readValue(body, Map.class);
            WorkflowDefinition def = MAPPER.convertValue(req.get("workflow"), WorkflowDefinition.class);
            Object rawInput = req.getOrDefault("input", "");
            String input = rawInput instanceof String s ? s : WorkflowJson.mapper().writeValueAsString(rawInput);

            var validation = GraphCompiler.validateForExecution(def, java.util.Set.of(), nodeCatalog);
            java.util.List<String> semRun = GraphSemanticsValidator.validate(def, nodeCatalog.registry());
            java.util.List<String> semRunErrors = new java.util.ArrayList<>();
            for (String s : semRun) {
                if (!s.startsWith("WARN:")) semRunErrors.add(s);
            }
            if (!validation.valid() || !semRunErrors.isEmpty()) {
                java.util.List<String> allRunErrors = new java.util.ArrayList<>(validation.errors());
                allRunErrors.addAll(semRunErrors);
                sendJson(ex, 400, Map.of("valid", false, "errors", allRunErrors));
                return;
            }

            WorkflowExecutor executor = new WorkflowExecutor(engine, store, null, agentStore, 5, "start", null, null, nodeCatalog);
            String result = executor.executeRunTransient(def, input, "opencode").result();
            sendJson(ex, 200, Map.of("result", result, "valid", true));
        });

        // Generate workflow from prompt
        server.createContext("/workflows/generate", ex -> {
            if (!"POST".equals(ex.getRequestMethod())) {
                sendJson(ex, 405, Map.of("error", "method not allowed"));
                return;
            }
            if (!GenerateConfig.enabled()) {
                sendJson(ex, 403, Map.of("error", "workflow generation disabled (ENGINE_WORKFLOW_GENERATE_ENABLED=false)"));
                return;
            }
            String body = readBody(ex);
            Map<String, Object> req;
            try {
                req = MAPPER.readValue(body, Map.class);
            } catch (Exception e) {
                sendJson(ex, 400, Map.of("error", "invalid JSON body"));
                return;
            }
            String prompt = (String) req.get("prompt");
            if (prompt == null || prompt.isBlank()) {
                sendJson(ex, 400, Map.of("error", "prompt is required"));
                return;
            }
            if (GenerateConfig.viaWorkflow()) {
                WorkflowDefinition authoring = store.get("sub_workflow_authoring");
                if (authoring != null) {
                    try {
                        String workflowId = "wf-" + java.util.UUID.randomUUID().toString().substring(0, 8);
                        String inputJson = WorkflowJson.mapper().writeValueAsString(Map.of(
                                "prompt", prompt,
                                "workflow_id", workflowId,
                                "persist", true));
                        WorkflowExecution execution = new WorkflowExecutor(engine, store, null, agentStore, 5, "start", null, null, nodeCatalog)
                                .executeRun(authoring, inputJson);
                        if (execution.failed()) {
                            sendJson(ex, 422, Map.of("error", execution.error() == null
                                    ? "workflow authoring failed" : execution.error(),
                                    "runId", execution.runId()));
                            return;
                        }
                        WorkflowDefinition generated = store.get(workflowId);
                        if (generated == null) {
                            sendJson(ex, 422, Map.of("error",
                                    "authoring workflow did not persist a definition",
                                    "runId", execution.runId()));
                            return;
                        }
                        sendJson(ex, 201, generated);
                        return;
                    } catch (Exception e) {
                        sendJson(ex, 500, Map.of("error", "workflow authoring failed: " + e.getMessage()));
                        return;
                    }
                }
            }
            try {
                WorkflowGenerator generator = new WorkflowGenerator(
                        p -> {
                            try {
                                de.augmentia.oc.engine.core.model.EngineResult r =
                                        engine.runPrompt(null, "build", p, null, false, null, null,
                                                de.augmentia.oc.engine.core.model.Principal.anonymous());
                                return r == null ? "" : (r.text() == null ? "" : r.text());
                            } catch (Exception e) {
                                throw new RuntimeException("LLM call failed: " + e.getMessage(), e);
                            }
                        },
                        store, WorkflowJson.mapper());
                WorkflowDefinition def = generator.generate(prompt);
                sendJson(ex, 201, def);
            } catch (IllegalArgumentException e) {
                sendJson(ex, 422, Map.of("error", e.getMessage()));
            } catch (Exception e) {
                sendJson(ex, 500, Map.of("error", "generation failed: " + e.getMessage()));
            }
        });

        server.setExecutor(java.util.concurrent.Executors.newFixedThreadPool(8));
        server.start();

        LOG.info("Workflow Runner started on " + bindHost + ":" + PORT);

        // Keep running
        Thread.currentThread().join();
    }

    private static String readBody(HttpExchange ex) throws IOException {
        byte[] bytes = ex.getRequestBody().readNBytes(MAX_BODY_BYTES + 1);
        if (bytes.length > MAX_BODY_BYTES) {
            throw new IOException("request body exceeds " + MAX_BODY_BYTES + " bytes");
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static void sendJson(HttpExchange ex, int status, Object data) throws IOException {
        byte[] bytes = MAPPER.writeValueAsBytes(data);
        ex.getResponseHeaders().set("Content-Type", "application/json");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}
