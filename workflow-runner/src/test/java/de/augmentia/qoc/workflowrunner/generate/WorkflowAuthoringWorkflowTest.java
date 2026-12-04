package de.augmentia.qoc.workflowrunner.generate;

import de.augmentia.oc.engine.runtime.step.StepResult;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.runner.DefaultNodeDispatcher;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatcher;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;
import de.augmentia.qoc.workflowrunner.runner.WorkflowEventSink;
import de.augmentia.qoc.workflowrunner.runner.WorkflowStepProviderImpl;
import de.augmentia.qoc.workflowrunner.store.AgentStorePort;
import de.augmentia.qoc.workflowrunner.store.InMemoryWorkflowStore;
import de.augmentia.qoc.workflowrunner.store.WorkflowJson;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Drives the real {@code sub_workflow_authoring} graph with a fake agent
 * dispatcher. The deterministic authoring nodes are executed for real, so the
 * test covers parse/build/validate, the repair loop and persistence order
 * without touching an LLM.
 */
class WorkflowAuthoringWorkflowTest {

    private static final String INVALID_PLAN = """
            {
              "workflowName": "broken",
              "description": "invalid first attempt",
              "steps": [
                { "agentRole": "a", "instruction": "x", "dependsOn": ["missing"] }
              ]
            }
            """;

    private static final String VALID_PLAN = """
            {
              "workflowName": "generated-test",
              "description": "valid second attempt",
              "steps": [
                { "agentRole": "analyzer", "instruction": "analyze", "tools": ["read"], "dependsOn": [] },
                { "agentRole": "summarizer", "instruction": "summarize", "dependsOn": ["analyzer"] }
              ]
            }
            """;

    @Test
    void inlineAgentResponseSchemasAreValid() throws Exception {
        WorkflowDefinition def = loadWorkflow();
        for (WorkflowDefinition.Agent agent : def.agents()) {
            if (agent.responseSchema() == null) continue;
            var parsed = de.augmentia.oc.engine.core.json.JsonSchema.parse(
                    de.augmentia.oc.engine.core.json.JsonValues.fromJava(agent.responseSchema()));
            assertTrue(parsed instanceof de.augmentia.oc.engine.core.json.Result.Ok,
                    "invalid responseSchema for " + agent.id() + ": " + parsed);
        }
    }

    @Test
    void retriesAnInvalidPlanAndPersistsTheValidWorkflow() throws Exception {
        WorkflowDefinition def = loadWorkflow();
        var validation = de.augmentia.qoc.workflowrunner.validation.GraphCompiler
                .validateForExecution(def, java.util.Set.of());
        assertTrue(validation.valid(), () -> String.join("\n", validation.errors()));

        InMemoryWorkflowStore store = new InMemoryWorkflowStore();
        MemoryAgentStore agents = new MemoryAgentStore();
        AtomicInteger architectCalls = new AtomicInteger();
        AtomicInteger reviewerCalls = new AtomicInteger();

        WorkflowContext ctx = drive(def, store, agents, architectCalls, reviewerCalls,
                prompt -> architectCalls.getAndIncrement() == 0 ? INVALID_PLAN : VALID_PLAN);

        assertEquals(2, architectCalls.get(), "invalid plan must trigger exactly one retry");
        assertEquals(1, reviewerCalls.get(), "reviewer runs only for a valid plan");
        assertEquals(1, store.list().size(), "exactly one workflow must be persisted");
        String workflowId = store.list().get(0);
        WorkflowDefinition generated = store.get(workflowId);
        assertNotNull(generated);
        assertEquals("generated-test", generated.name());
        assertEquals(2, generated.agents().size());
        assertTrue(generated.agents().stream().allMatch(a -> a.id().startsWith("gen-" + workflowId + "-")));
        assertEquals(2, agents.list().size());
        assertEquals("PERSISTED", ((Map<?, ?>) ctx.getNodeOutput("n_persist")).get("status"));
    }

    @Test
    void keepsRetryingAndFinishesWithoutPersistingWhenThePlanStaysInvalid() throws Exception {
        WorkflowDefinition def = loadWorkflow();
        InMemoryWorkflowStore store = new InMemoryWorkflowStore();
        MemoryAgentStore agents = new MemoryAgentStore();
        AtomicInteger architectCalls = new AtomicInteger();
        AtomicInteger reviewerCalls = new AtomicInteger();

        WorkflowContext ctx = drive(def, store, agents, architectCalls, reviewerCalls,
                prompt -> INVALID_PLAN);

        assertEquals(4, architectCalls.get(), "three loop attempts plus the initial visit");
        assertEquals(0, reviewerCalls.get());
        assertTrue(store.list().isEmpty(), "invalid plans must never be persisted");
        assertTrue(agents.list().isEmpty(), "invalid plans must not leave orphaned agents");
        assertEquals("end_failed", ctx.getCurrentNodeId(),
                "the failure end node must be the final position");
    }

    private static WorkflowContext drive(WorkflowDefinition def,
                                         InMemoryWorkflowStore store,
                                         AgentStorePort agents,
                                         AtomicInteger architectCalls,
                                         AtomicInteger reviewerCalls,
                                         java.util.function.IntFunction<String> architectResult) {
        DefaultNodeDispatcher real = new DefaultNodeDispatcher(null, store, null, agents);
        NodeDispatcher dispatcher = (node, d, ctx, input) -> {
            if ("agent".equals(node.type())) {
                if ("n_architect".equals(node.id())) {
                    int call = architectCalls.getAndIncrement();
                    return new NodeResult(architectResult.apply(call), Map.of(), null);
                }
                if ("n_contract_review".equals(node.id())) {
                    reviewerCalls.incrementAndGet();
                    Map<String, Object> structured = Map.of("warnings", List.of("no outputContract"));
                    return new NodeResult("reviewed", structured, null);
                }
            }
            return real.dispatch(node, d, ctx, input);
        };

        WorkflowStepProviderImpl provider = new WorkflowStepProviderImpl(
                def, dispatcher, WorkflowEventSink.none());
        WorkflowContext ctx = new WorkflowContext();
        String prompt = "Build a workflow for reviewing Java code.";
        ctx.setInitialPrompt(prompt);
        ctx.setInitialInput(prompt);
        ctx.setState("lastResult", prompt);

        for (int step = 1; step <= 50; step++) {
            StepResult result = provider.provideStep(step, ctx);
            if (result instanceof StepResult.WorkflowDone) return ctx;
            if (result instanceof StepResult.Failed failed) {
                throw new AssertionError("authoring workflow failed at step " + step + ": "
                        + failed.message());
            }
        }
        throw new AssertionError("authoring workflow did not finish within 50 steps");
    }

    private static WorkflowDefinition loadWorkflow() throws Exception {
        for (String candidate : List.of(
                "../../qoc-config/workflows/sub_workflow_authoring.json",
                "qoc-config/workflows/sub_workflow_authoring.json",
                "/data/qoc-config/workflows/sub_workflow_authoring.json")) {
            Path path = Path.of(candidate);
            if (Files.isRegularFile(path)) {
                return WorkflowJson.read(Files.readString(path));
            }
        }
        assumeTrue(false, "sub_workflow_authoring.json not found");
        throw new IllegalStateException("unreachable");
    }

    private static final class MemoryAgentStore implements AgentStorePort {
        private final Map<String, WorkflowDefinition.Agent> agents = new LinkedHashMap<>();

        @Override
        public WorkflowDefinition.Agent get(String id) {
            return agents.get(id);
        }

        @Override
        public boolean delete(String id) {
            return agents.remove(id) != null;
        }

        @Override
        public List<String> list() {
            return new ArrayList<>(agents.keySet());
        }

        @Override
        public List<WorkflowDefinition.Agent> listAll() {
            return new ArrayList<>(agents.values());
        }

        @Override
        public List<WorkflowDefinition.Agent> listAll(String userId, boolean isAdmin) {
            return listAll();
        }

        @Override
        public WorkflowDefinition.Agent save(String id, WorkflowDefinition.Agent agent) {
            agents.put(id, agent);
            return agent;
        }

        @Override
        public WorkflowDefinition.Agent create(String name) {
            throw new UnsupportedOperationException("not needed");
        }
    }
}
