package de.augmentia.oc.engine.runtime.tool.subagent;

import de.augmentia.oc.engine.core.contract.permission.PermissionDenied;
import de.augmentia.oc.engine.core.contract.permission.PermissionGate;
import de.augmentia.oc.engine.core.contract.tool.ToolContext;
import de.augmentia.oc.engine.core.contract.tool.ToolOutcome;
import de.augmentia.oc.engine.core.contract.tool.ToolResult;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.CallId;
import de.augmentia.oc.engine.core.model.MessageId;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.model.TokenCount;
import de.augmentia.oc.engine.core.model.ToolContent;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Behavioral tests for the opt-in parallel {@code subagent(tasks=[...])}
 * batch. The default stays sequential and fail-fast; {@code parallel=true}
 * fans out with partial results.
 */
class SubagentToolParallelBatchTest {

    @Test
    void parallelBatchRunsTasksConcurrently() {
        AtomicInteger active = new AtomicInteger();
        AtomicInteger maxActive = new AtomicInteger();
        CountDownLatch bothStarted = new CountDownLatch(2);

        SubagentTool tool = new SubagentTool((parent, agent, prompt, depth, principal) -> {
            maxActive.accumulateAndGet(active.incrementAndGet(), Math::max);
            bothStarted.countDown();
            try {
                if (!bothStarted.await(2, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("tasks did not start concurrently");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted", e);
            } finally {
                active.decrementAndGet();
            }
            return new SubagentRunner.SubagentResult(agent + ":" + prompt, TokenCount.of(1, 1));
        }, request -> { });

        ToolContext context = context();
        try {
            ToolOutcome outcome = execute(tool, batch(true,
                    task("a", "one", "first"),
                    task("b", "two", "second")), context);

            assertThat(outcome).isInstanceOf(ToolOutcome.Ok.class);
            ToolOutcome.Ok ok = (ToolOutcome.Ok) outcome;
            assertThat(maxActive).hasValue(2);
            assertThat(ok.result().metadata())
                    .containsEntry("tasks", 2)
                    .containsEntry("succeeded", 2)
                    .containsEntry("failed", 0)
                    .containsEntry("tokens", 4L)
                    .containsEntry("parallel", true);
            assertThat(text(ok.result())).contains("first: a:one").contains("second: b:two");

            assertThat(tool.backgroundTasks().list(context.sessionId()))
                    .hasSize(2)
                    .allSatisfy(snapshot -> assertThat(snapshot.state())
                            .isEqualTo(BackgroundTasks.State.SUCCEEDED));
        } finally {
            tool.close();
        }
    }

    @Test
    void parallelBatchPreservesDeclarationOrder() {
        SubagentTool tool = new SubagentTool((parent, agent, prompt, depth, principal) -> {
            sleep("slow".equals(prompt) ? 150 : 10);
            return new SubagentRunner.SubagentResult(agent + ":" + prompt, TokenCount.zero());
        }, request -> { });

        try {
            ToolOutcome outcome = execute(tool, batch(true,
                    task("a", "slow", "first"),
                    task("b", "fast", "second")), context());

            assertThat(outcome).isInstanceOf(ToolOutcome.Ok.class);
            String text = text(((ToolOutcome.Ok) outcome).result());
            assertThat(text.indexOf("first: a:slow"))
                    .isLessThan(text.indexOf("second: b:fast"));
        } finally {
            tool.close();
        }
    }

    @Test
    void parallelBatchReturnsPartialResultsWhenATaskFails() {
        SubagentTool tool = new SubagentTool((parent, agent, prompt, depth, principal) -> {
            if ("bad".equals(agent)) throw new IllegalStateException("boom");
            return new SubagentRunner.SubagentResult("ok-" + prompt, TokenCount.of(2, 3));
        }, request -> { });

        try {
            ToolOutcome outcome = execute(tool, batch(true,
                    task("bad", "broken", "first"),
                    task("good", "works", "second")), context());

            assertThat(outcome).isInstanceOf(ToolOutcome.Ok.class);
            ToolOutcome.Ok ok = (ToolOutcome.Ok) outcome;
            assertThat(ok.result().metadata())
                    .containsEntry("tasks", 2)
                    .containsEntry("succeeded", 1)
                    .containsEntry("failed", 1)
                    .containsEntry("tokens", 5L);
            assertThat(text(ok.result()))
                    .contains("first: failed: boom")
                    .contains("second: ok-works");
        } finally {
            tool.close();
        }
    }

    @Test
    void parallelBatchFailsWhenEveryTaskFails() {
        SubagentTool tool = new SubagentTool((parent, agent, prompt, depth, principal) -> {
            throw new IllegalStateException(agent + " exploded");
        }, request -> { });

        try {
            ToolOutcome outcome = execute(tool, batch(true,
                    task("a", "one", "first"),
                    task("b", "two", "second")), context());

            assertThat(outcome).isInstanceOf(ToolOutcome.Failed.class);
            ToolOutcome.Failed failed = (ToolOutcome.Failed) outcome;
            assertThat(failed.metadata())
                    .containsEntry("tasks", 2)
                    .containsEntry("succeeded", 0)
                    .containsEntry("failed", 2);
            assertThat(failed.error().message())
                    .contains("first: failed: a exploded")
                    .contains("second: failed: b exploded");
        } finally {
            tool.close();
        }
    }

    @Test
    void permissionDenialOnlyAffectsTheDeniedTask() {
        AtomicInteger runnerCalls = new AtomicInteger();
        SubagentTool tool = new SubagentTool((parent, agent, prompt, depth, principal) -> {
            runnerCalls.incrementAndGet();
            return new SubagentRunner.SubagentResult("ok-" + agent, TokenCount.zero());
        }, request -> {
            if (request.resources().contains("blocked")) {
                throw new PermissionDenied(request, "blocked by policy");
            }
        });

        try {
            ToolOutcome outcome = execute(tool, batch(true,
                    task("blocked", "nope", "first"),
                    task("allowed", "yes", "second")), context());

            assertThat(outcome).isInstanceOf(ToolOutcome.Ok.class);
            ToolOutcome.Ok ok = (ToolOutcome.Ok) outcome;
            assertThat(runnerCalls).hasValue(1);
            assertThat(ok.result().metadata())
                    .containsEntry("succeeded", 1)
                    .containsEntry("failed", 1);
            assertThat(text(ok.result()))
                    .contains("first: failed: blocked by policy")
                    .contains("second: ok-allowed");
        } finally {
            tool.close();
        }
    }

    @Test
    void sequentialBatchRemainsTheDefaultAndFailsFast() {
        AtomicInteger runnerCalls = new AtomicInteger();
        AtomicInteger active = new AtomicInteger();
        AtomicInteger maxActive = new AtomicInteger();

        SubagentTool tool = new SubagentTool((parent, agent, prompt, depth, principal) -> {
            runnerCalls.incrementAndGet();
            maxActive.accumulateAndGet(active.incrementAndGet(), Math::max);
            try {
                sleep(20);
                if ("bad".equals(agent)) throw new IllegalStateException("boom");
                return new SubagentRunner.SubagentResult("ok-" + agent, TokenCount.zero());
            } finally {
                active.decrementAndGet();
            }
        }, request -> { });

        try {
            ToolOutcome outcome = execute(tool, batch(false,
                    task("bad", "broken", "first"),
                    task("good", "never", "second")), context());

            assertThat(outcome).isInstanceOf(ToolOutcome.Failed.class);
            assertThat(runnerCalls).hasValue(1);
            assertThat(maxActive).hasValue(1);
        } finally {
            tool.close();
        }
    }

    @Test
    void interruptingTheCallerCancelsTheBatch() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        SubagentTool tool = new SubagentTool((parent, agent, prompt, depth, principal) -> {
            started.countDown();
            try {
                Thread.sleep(60_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted", e);
            }
            return new SubagentRunner.SubagentResult("late", TokenCount.zero());
        }, request -> { });

        AtomicReference<ToolOutcome> outcome = new AtomicReference<>();
        ToolContext context = context();
        Thread caller = new Thread(() -> outcome.set(execute(tool, batch(true,
                task("a", "one", "first"),
                task("b", "two", "second")), context)));
        try {
            caller.start();
            assertThat(started.await(2, TimeUnit.SECONDS)).isTrue();
            caller.interrupt();
            caller.join(5_000);
            assertThat(caller.isAlive()).isFalse();
            assertThat(outcome.get()).isInstanceOf(ToolOutcome.Failed.class);
            ToolOutcome.Failed failed = (ToolOutcome.Failed) outcome.get();
            assertThat(failed.error().type()).isEqualTo("interrupted");
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (System.nanoTime() < deadline
                    && tool.backgroundTasks().list(context.sessionId()).stream()
                            .anyMatch(BackgroundTasks.Snapshot::running)) {
                Thread.sleep(10);
            }
            assertThat(tool.backgroundTasks().list(context.sessionId()))
                    .isNotEmpty()
                    .allSatisfy(snapshot -> assertThat(snapshot.state())
                            .isIn(BackgroundTasks.State.CANCELLED,
                                    BackgroundTasks.State.FAILED));
        } finally {
            caller.interrupt();
            tool.close();
        }
    }

    @Test
    void invalidTaskIsRejectedBeforeAnyTaskStarts() {
        AtomicInteger runnerCalls = new AtomicInteger();
        SubagentTool tool = new SubagentTool((parent, agent, prompt, depth, principal) -> {
            runnerCalls.incrementAndGet();
            return new SubagentRunner.SubagentResult("ok", TokenCount.zero());
        }, request -> { });

        Map<String, JsonValue> missingAgent = new LinkedHashMap<>();
        missingAgent.put("prompt", JsonValue.of("no agent"));

        try {
            ToolOutcome outcome = execute(tool, batch(true,
                    JsonValue.of(missingAgent),
                    task("b", "two", "second")), context());

            assertThat(outcome).isInstanceOf(ToolOutcome.Failed.class);
            assertThat(runnerCalls).hasValue(0);
        } finally {
            tool.close();
        }
    }

    private static ToolOutcome execute(SubagentTool tool, JsonValue input, ToolContext context) {
        return SubagentTool.definition(tool).execute().execute(input, context);
    }

    private static JsonValue batch(boolean parallel, JsonValue... tasks) {
        Map<String, JsonValue> input = new LinkedHashMap<>();
        input.put("parallel", JsonValue.of(parallel));
        input.put("tasks", JsonValue.of(List.of(tasks)));
        return JsonValue.of(input);
    }

    private static JsonValue task(String agent, String prompt, String name) {
        Map<String, JsonValue> task = new LinkedHashMap<>();
        task.put("agent", JsonValue.of(agent));
        task.put("prompt", JsonValue.of(prompt));
        task.put("name", JsonValue.of(name));
        return JsonValue.of(task);
    }

    private static String text(ToolResult result) {
        return result.content().stream()
                .map(content -> content instanceof ToolContent.TextItem item ? item.text() : "")
                .reduce("", String::concat);
    }

    private static ToolContext context() {
        return new ToolContext(SessionId.create(), AgentId.create(), MessageId.create(), CallId.create());
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
