package de.augmentia.oc.engine.runtime.tool.subagent;

import de.augmentia.oc.engine.core.contract.permission.PermissionGate;
import de.augmentia.oc.engine.core.contract.permission.PermissionRequest;
import de.augmentia.oc.engine.core.contract.tool.ToolContext;
import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.contract.tool.ToolOutcome;
import de.augmentia.oc.engine.core.contract.tool.ToolResult;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.json.Schema;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.PermissionRequestId;
import de.augmentia.oc.engine.core.model.SessionError;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.model.TokenCount;
import de.augmentia.oc.engine.core.model.ToolContent;
import de.augmentia.oc.engine.core.model.ToolName;
import de.augmentia.oc.engine.runtime.tool.JsonArgs;
import de.augmentia.oc.engine.runtime.tool.fs.ReadTool;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;

/**
 * {@code subagent}: delegates a task to a specialized agent in a child session.
 * The subagent runs to completion and its final text response is returned as
 * tool output.
 */
public final class SubagentTool {

    public static final int DEFAULT_MAX_DEPTH = 2;

    /** Upper bound for concurrent tasks inside one parallel batch. */
    static int maxParallelBatch() {
        int value = Integer.getInteger("engine.subagent.max-parallel",
                Integer.parseInt(System.getenv().getOrDefault("ENGINE_SUBAGENT_MAX_PARALLEL", "4")));
        return Math.max(1, value);
    }

    private static final ExecutorService BATCH_EXECUTOR =
            Executors.newVirtualThreadPerTaskExecutor();

    private volatile SubagentRunner runner;
    private final PermissionGate permissionGate;
    private final BackgroundTasks backgroundTasks = new BackgroundTasks();

    public SubagentTool(SubagentRunner runner, PermissionGate permissionGate) {
        this.runner = runner;
        this.permissionGate = permissionGate;
    }

    /** Session-scoped registry for background tasks; used by the task tool and HTTP surface. */
    public BackgroundTasks backgroundTasks() {
        return backgroundTasks;
    }

    /** Cancels and forgets all background tasks of a session. */
    public void closeSession(de.augmentia.oc.engine.core.model.SessionId session) {
        backgroundTasks.closeSession(session);
    }

    public void close() {
        backgroundTasks.closeAll();
    }

    public void setRunner(SubagentRunner runner) {
        this.runner = runner;
    }

    public static ToolDefinition definition(SubagentTool tool) {
        if (tool == null) throw new IllegalArgumentException("tool must not be null");
        Schema task = Schema.obj(Map.of(
                "agent", Schema.str(),
                "prompt", Schema.str(),
                "name", Schema.opt(Schema.str())));
        Schema input = Schema.obj(Map.of(
                "agent", Schema.opt(Schema.str()),
                "prompt", Schema.opt(Schema.str()),
                "description", Schema.opt(Schema.str()),
                "background", Schema.opt(Schema.bool()),
                "parallel", Schema.opt(Schema.bool()),
                "tasks", Schema.opt(Schema.arr(task))));
        return new ToolDefinition(new ToolName("subagent"),
                "Delegate a task to a specialized subagent. Use tasks[] for a batch; "
                        + "set parallel=true to run the batch concurrently.",
                input, Option.none(),
                (value, context) -> {
                    SubagentRunner r = tool.runner;
                    if (r == null) return ReadTool.failure("subagent", "subagent runner not wired");
                    boolean background = JsonArgs.boolOr(value, "background", false);
                    if (background) {
                        return tool.executeBackground(r, value, context);
                    }
                    return execute(r, tool.permissionGate, tool.backgroundTasks, value, context);
                },
                null);
    }

    static ToolOutcome execute(SubagentRunner runner, PermissionGate permissionGate, JsonValue value,
                               de.augmentia.oc.engine.core.contract.tool.ToolContext context) {
        return execute(runner, permissionGate, null, value, context);
    }

    static ToolOutcome execute(SubagentRunner runner, PermissionGate permissionGate, BackgroundTasks tasksRegistry,
                               JsonValue value, ToolContext context) {
        try {
            JsonValue tasks = JsonArgs.field(value, "tasks");
            if (tasks instanceof JsonValue.Arr arr && !arr.values().isEmpty()) {
                boolean parallel = JsonArgs.boolOr(value, "parallel", false);
                return parallel
                        ? executeBatchParallel(runner, permissionGate, tasksRegistry, arr, context)
                        : executeBatch(runner, permissionGate, tasksRegistry, arr, context);
            }
            String agent = JsonArgs.requiredString(value, "agent");
            String prompt = JsonArgs.requiredString(value, "prompt");
            return runSingle(runner, permissionGate, tasksRegistry, agent, prompt, context).outcome();
        } catch (IllegalArgumentException e) {
            return ReadTool.failure("subagent", e.getMessage());
        } catch (RuntimeException e) {
            return ReadTool.failure("subagent", e.getMessage());
        }
    }

    private static SingleTaskResult runSingle(SubagentRunner runner, PermissionGate permissionGate,
                                              BackgroundTasks tasksRegistry, String agent, String prompt,
                                              ToolContext context) {
        if (permissionGate != null) {
            PermissionRequest req = new PermissionRequest(
                    PermissionRequestId.create(),
                    context.sessionId(),
                    "subagent",
                    List.of(agent),
                    List.of(agent),
                    Map.of("tool", "subagent", "agent", agent),
                    null, null);
            permissionGate.assertAllowed(req);
        }

        String taskId = tasksRegistry == null ? null : tasksRegistry.create(context.sessionId(), agent);
        try {
            SubagentRunner.SubagentResult result = runner.run(context.sessionId(), agent, prompt, 0, context.principal());
            if (tasksRegistry != null && taskId != null) tasksRegistry.succeed(taskId, result);
            String text = result.text().isBlank() ? "Subagent completed with no text output." : result.text();
            ToolOutcome outcome = new ToolOutcome.Ok(new ToolResult(Option.none(),
                    List.of(new ToolContent.TextItem(text)),
                    Map.of("agent", agent, "tokens", result.usage().total())));
            return new SingleTaskResult(outcome, result.usage());
        } catch (RuntimeException e) {
            if (tasksRegistry != null && taskId != null) {
                if (Thread.currentThread().isInterrupted()) {
                    tasksRegistry.cancel(context.sessionId(), taskId);
                } else {
                    tasksRegistry.fail(taskId, e);
                }
            }
            throw e;
        }
    }

    private static ToolOutcome executeBatch(SubagentRunner runner, PermissionGate permissionGate,
                                            BackgroundTasks tasksRegistry, JsonValue.Arr tasks,
                                            ToolContext context) {
        StringBuilder output = new StringBuilder();
        int index = 0;
        for (JsonValue task : tasks.values()) {
            index++;
            String agent = JsonArgs.requiredString(task, "agent");
            String prompt = JsonArgs.requiredString(task, "prompt");
            String name = JsonArgs.string(task, "name");
            ToolOutcome outcome = execute(runner, permissionGate, tasksRegistry,
                    JsonValue.of(Map.of("agent", JsonValue.of(agent),
                            "prompt", JsonValue.of(prompt))), context);
            if (outcome instanceof ToolOutcome.Failed failed) {
                return new ToolOutcome.Failed(failed.error(), Map.of(
                        "taskIndex", index, "taskName", name == null ? agent : name));
            }
            String text = text(((ToolOutcome.Ok) outcome).result());
            output.append(name == null ? "task-" + index : name)
                    .append(": ").append(text).append('\n');
        }
        return new ToolOutcome.Ok(new ToolResult(Option.none(),
                List.of(new ToolContent.TextItem(output.toString().stripTrailing())),
                Map.of("tasks", tasks.values().size())));
    }

    /**
     * Runs a {@code tasks[]} batch concurrently and returns one partial result
     * per task, in declaration order. A failing task does not abort the other
     * tasks. The batch as a whole only fails when every task failed.
     */
    private static ToolOutcome executeBatchParallel(SubagentRunner runner, PermissionGate permissionGate,
                                                    BackgroundTasks tasksRegistry, JsonValue.Arr tasks,
                                                    ToolContext context) {
        List<BatchTask> parsed = new ArrayList<>(tasks.values().size());
        int index = 0;
        for (JsonValue task : tasks.values()) {
            index++;
            String agent = JsonArgs.requiredString(task, "agent");
            String prompt = JsonArgs.requiredString(task, "prompt");
            String name = JsonArgs.string(task, "name");
            parsed.add(new BatchTask(name == null ? "task-" + index : name, agent, prompt));
        }

        Semaphore slots = new Semaphore(Math.min(parsed.size(), maxParallelBatch()));
        List<Callable<BatchResult>> calls = new ArrayList<>(parsed.size());
        for (BatchTask task : parsed) {
            calls.add(() -> {
                slots.acquire();
                try {
                    return runBatchTask(runner, permissionGate, tasksRegistry, task, context);
                } finally {
                    slots.release();
                }
            });
        }

        List<Future<BatchResult>> futures;
        try {
            futures = BATCH_EXECUTOR.invokeAll(calls);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return interruptedBatch(parsed.size());
        }

        List<BatchResult> results = new ArrayList<>(parsed.size());
        for (int i = 0; i < futures.size(); i++) {
            try {
                results.add(futures.get(i).get());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                futures.forEach(future -> future.cancel(true));
                return interruptedBatch(parsed.size());
            } catch (CancellationException e) {
                results.add(BatchResult.cancelled(parsed.get(i)));
            } catch (ExecutionException e) {
                Throwable cause = e.getCause() == null ? e : e.getCause();
                results.add(BatchResult.failed(parsed.get(i), cause));
            }
        }
        return aggregateBatch(results);
    }

    private static BatchResult runBatchTask(SubagentRunner runner, PermissionGate permissionGate,
                                            BackgroundTasks tasksRegistry, BatchTask task, ToolContext context) {
        try {
            SingleTaskResult single = runSingle(runner, permissionGate, tasksRegistry,
                    task.agent(), task.prompt(), context);
            if (single.outcome() instanceof ToolOutcome.Ok ok) {
                return BatchResult.ok(task, text(ok.result()), single.usage());
            }
            return BatchResult.failed(task, "unexpected outcome: "
                    + single.outcome().getClass().getSimpleName());
        } catch (RuntimeException e) {
            return BatchResult.failed(task, e);
        }
    }

    private static ToolOutcome aggregateBatch(List<BatchResult> results) {
        StringBuilder output = new StringBuilder();
        long tokens = 0;
        int succeeded = 0;
        int failed = 0;
        for (BatchResult result : results) {
            if (result.ok()) {
                succeeded++;
                tokens += result.usage().total();
                output.append(result.task().name()).append(": ").append(result.text());
            } else {
                failed++;
                output.append(result.task().name()).append(": failed: ").append(result.error());
            }
            output.append('\n');
        }

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("tasks", results.size());
        metadata.put("succeeded", succeeded);
        metadata.put("failed", failed);
        metadata.put("tokens", tokens);
        metadata.put("parallel", true);

        String text = output.toString().stripTrailing();
        if (succeeded == 0 && failed > 0) {
            return new ToolOutcome.Failed(new SessionError.ToolExecutionError("batch_failed", text), metadata);
        }
        return new ToolOutcome.Ok(new ToolResult(Option.none(),
                List.of(new ToolContent.TextItem(text)), metadata));
    }

    private static ToolOutcome interruptedBatch(int taskCount) {
        return new ToolOutcome.Failed(new SessionError.ToolExecutionError(
                "interrupted", "subagent batch interrupted"),
                Map.of("tasks", taskCount, "parallel", true));
    }

    private static String text(ToolResult result) {
        return result.content().stream()
                .map(content -> content instanceof ToolContent.TextItem item ? item.text() : "")
                .reduce("", String::concat);
    }

    private record BatchTask(String name, String agent, String prompt) {}

    private record SingleTaskResult(ToolOutcome outcome, TokenCount usage) {}

    private record BatchResult(BatchTask task, boolean ok, String text, String error, TokenCount usage) {

        private static BatchResult ok(BatchTask task, String text, TokenCount usage) {
            return new BatchResult(task, true, text == null ? "" : text, "",
                    usage == null ? TokenCount.zero() : usage);
        }

        private static BatchResult failed(BatchTask task, Throwable error) {
            String message = error == null ? "failed"
                    : (error.getMessage() == null || error.getMessage().isBlank()
                            ? error.getClass().getSimpleName() : error.getMessage());
            return new BatchResult(task, false, "", message, TokenCount.zero());
        }

        private static BatchResult failed(BatchTask task, String error) {
            return new BatchResult(task, false, "", error == null ? "failed" : error, TokenCount.zero());
        }

        private static BatchResult cancelled(BatchTask task) {
            return new BatchResult(task, false, "", "cancelled", TokenCount.zero());
        }
    }

    ToolOutcome executeBackground(SubagentRunner runner, JsonValue value,
                                  de.augmentia.oc.engine.core.contract.tool.ToolContext context) {
        try {
            String agent = JsonArgs.requiredString(value, "agent");
            String prompt = JsonArgs.requiredString(value, "prompt");

            if (permissionGate != null) {
                PermissionRequest req = new PermissionRequest(
                        PermissionRequestId.create(),
                        context.sessionId(),
                        "subagent",
                        List.of(agent),
                        List.of(agent),
                        Map.of("tool", "subagent", "agent", agent, "background", true),
                        null, null);
                permissionGate.assertAllowed(req);
            }

            String existing = backgroundTasks.findRunning(context.sessionId(), agent, prompt);
            if (existing != null) {
                return new ToolOutcome.Ok(new ToolResult(Option.none(),
                        List.of(new ToolContent.TextItem("Subagent already running as task " + existing)),
                        Map.of("taskId", existing, "deduplicated", true)));
            }

            String taskId = backgroundTasks.create(context.sessionId(), agent, prompt);
            Thread thread = Thread.ofVirtual().name("subagent-" + taskId).unstarted(() -> {
                try {
                    SubagentRunner.SubagentResult result = runner.run(context.sessionId(), agent, prompt, 0, context.principal());
                    if (result == null) {
                        backgroundTasks.fail(taskId, new IllegalStateException("subagent returned no result"));
                    } else {
                        backgroundTasks.succeed(taskId, result);
                    }
                } catch (Throwable error) {
                    // A background failure must remain visible in the task registry.
                    backgroundTasks.fail(taskId, error);
                }
            });
            backgroundTasks.attach(taskId, thread);
            thread.start();

            return new ToolOutcome.Ok(new ToolResult(Option.none(),
                    List.of(new ToolContent.TextItem(
                            "Subagent launched in background. Task ID: " + taskId
                                    + ". Use task(action=status|wait|cancel, id=" + taskId + ") to inspect it.")),
                    Map.of("agent", agent, "status", "running", "taskId", taskId)));
        } catch (IllegalArgumentException e) {
            return ReadTool.failure("subagent", e.getMessage());
        } catch (RuntimeException e) {
            return ReadTool.failure("subagent", e.getMessage());
        }
    }
}