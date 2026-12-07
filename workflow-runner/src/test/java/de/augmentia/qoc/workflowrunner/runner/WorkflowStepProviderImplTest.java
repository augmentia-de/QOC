package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.oc.engine.core.model.FinishReason;
import de.augmentia.oc.engine.core.model.TokenCount;
import de.augmentia.oc.engine.runtime.step.StepResult;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class WorkflowStepProviderImplTest {

    private static WorkflowDefinition minimalDef() {
        WorkflowDefinition.Node start = new WorkflowDefinition.Node(
                "start", "start", new WorkflowDefinition.Point(0, 0),
                new WorkflowDefinition.NodeData("Start", "", false, "human", 3, "",
                        List.of(), "all", null, List.of(), "", "", null, "", "", Map.of(), null));
        WorkflowDefinition.Node end = new WorkflowDefinition.Node(
                "end", "end", new WorkflowDefinition.Point(10, 0),
                new WorkflowDefinition.NodeData("End", "", false, "human", 3, "",
                        List.of(), "all", null, List.of(), "", "", null, "", "", Map.of(), null));
        WorkflowDefinition.Edge edge = new WorkflowDefinition.Edge("e1", "start", "end", null, null);
        return new WorkflowDefinition("wf", "wf", "1.0.0", "draft",
                List.of(start, end), List.of(edge), List.of(), "owner", "");
    }

    @Test
    void doneReturnsWorkflowDone() {
        WorkflowDefinition def = minimalDef();
        WorkflowContext ctx = new WorkflowContext();
        ctx.setCurrentNodeId("end");
        WorkflowStepProviderImpl provider = new WorkflowStepProviderImpl(def, null, WorkflowEventSink.none());
        // Node "end" has no outgoing edge -> DONE
        StepResult result = provider.provideStep(1, ctx);
        assertInstanceOf(StepResult.WorkflowDone.class, result);
    }

    @Test
    void nodeResultPausedReturnsPaused() {
        // Use a dispatcher that returns PAUSED.
        WorkflowDefinition def = minimalDef();
        WorkflowContext ctx = new WorkflowContext(); // currentNodeId null -> start
        NodeDispatcher dispatcher = (node, d, c, input) -> NodeResult.paused("a1", "/approve/a1");
        WorkflowStepProviderImpl provider = new WorkflowStepProviderImpl(def, dispatcher, WorkflowEventSink.none());
        StepResult result = provider.provideStep(1, ctx);
        assertInstanceOf(StepResult.Paused.class, result);
        assertEquals("a1", ((StepResult.Paused) result).approvalId());
    }

    @Test
    void pausedNodeIsReenteredAfterResumeAndAppliesDecision() {
        WorkflowDefinition.Node start = new WorkflowDefinition.Node(
                "start", "start", new WorkflowDefinition.Point(0, 0),
                new WorkflowDefinition.NodeData("Start", "", false, "human", 3, "",
                        List.of(), "all", null, List.of(), "", "", null, "", "", Map.of(), null));
        WorkflowDefinition.Node hitl = new WorkflowDefinition.Node(
                "hitl", "hitl", new WorkflowDefinition.Point(10, 0),
                new WorkflowDefinition.NodeData("Approve", "", true, "human", 3, "",
                        List.of(), "all", null, List.of(), "", "", null, "", "", Map.of(), null));
        WorkflowDefinition.Node end = new WorkflowDefinition.Node(
                "end", "end", new WorkflowDefinition.Point(20, 0),
                new WorkflowDefinition.NodeData("End", "", false, "human", 3, "",
                        List.of(), "all", null, List.of(), "", "", null, "", "", Map.of(), null));
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0.0", "draft",
                List.of(start, hitl, end),
                List.of(new WorkflowDefinition.Edge("e1", "start", "hitl", null, null),
                        new WorkflowDefinition.Edge("e2", "hitl", "end", null, null)),
                List.of(), "owner", "");

        WorkflowContext ctx = new WorkflowContext();
        AtomicInteger hitlCalls = new AtomicInteger();
        NodeDispatcher dispatcher = (node, d, c, input) -> {
            if (!"hitl".equals(node.id())) {
                return new NodeResult("ok", Map.of(), null);
            }
            hitlCalls.incrementAndGet();
            Object decision = c.getState("hitl_decision");
            if (decision == null) {
                return NodeResult.paused("a1", Map.of("approval", "pending"));
            }
            c.setState("hitl_decision", null);
            return new NodeResult("approved", Map.of("status", "APPROVED"), null);
        };
        WorkflowStepProviderImpl provider = new WorkflowStepProviderImpl(def, dispatcher);

        assertInstanceOf(StepResult.Finished.class, provider.provideStep(1, ctx)); // start
        assertInstanceOf(StepResult.Paused.class, provider.provideStep(2, ctx));   // hitl pauses

        // The graph position stays at the previous node so resume re-enters hitl.
        assertEquals("start", ctx.getCurrentNodeId());
        assertEquals(0, ctx.getNodeExecutionCount("hitl"));

        ctx.setState("hitl_decision", "approve"); // what WorkflowExecutor.resume stores
        assertInstanceOf(StepResult.Finished.class, provider.provideStep(3, ctx)); // hitl resumes
        assertEquals(2, hitlCalls.get());
        assertEquals("hitl", ctx.getCurrentNodeId());

        assertInstanceOf(StepResult.Finished.class, provider.provideStep(4, ctx)); // end
        assertInstanceOf(StepResult.WorkflowDone.class, provider.provideStep(5, ctx));
    }

    @Test
    void nodeResultCompletedReturnsFinishedWithUsage() {
        WorkflowDefinition def = minimalDef();
        WorkflowContext ctx = new WorkflowContext();
        NodeDispatcher dispatcher = (node, d, c, input) ->
                new NodeResult("ok", Map.of("status", "done"), "child-1", NodeResult.Status.COMPLETED,
                        null, null, TokenCount.of(3, 4));
        WorkflowStepProviderImpl provider = new WorkflowStepProviderImpl(def, dispatcher, WorkflowEventSink.none());
        StepResult result = provider.provideStep(1, ctx);
        assertInstanceOf(StepResult.Finished.class, result);
        assertEquals(3, ((StepResult.Finished) result).usage().input());
        assertEquals(4, ((StepResult.Finished) result).usage().output());
    }

    @Test
    void gateStatusIsMirroredIntoLastStatusForEdgeConditions() {
        WorkflowDefinition.Node start = new WorkflowDefinition.Node(
                "start", "start", new WorkflowDefinition.Point(0, 0),
                new WorkflowDefinition.NodeData("Start", "", false, "human", 3, "",
                        List.of(), "all", null, List.of(), "", "", null, "", "", Map.of(), null));
        WorkflowDefinition.Node gate = new WorkflowDefinition.Node(
                "gate", "node_gate_compile_and_unit", new WorkflowDefinition.Point(10, 0),
                new WorkflowDefinition.NodeData("Gate", "", false, "human", 3, "",
                        List.of(), "all", null, List.of(), "", "", null, "", "", Map.of(), null));
        WorkflowDefinition.Node end = new WorkflowDefinition.Node(
                "end", "end", new WorkflowDefinition.Point(20, 0),
                new WorkflowDefinition.NodeData("End", "", false, "human", 3, "",
                        List.of(), "all", null, List.of(), "", "", null, "", "", Map.of(), null));
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0.0", "draft",
                List.of(start, gate, end),
                List.of(new WorkflowDefinition.Edge("e1", "start", "gate", null, null),
                        new WorkflowDefinition.Edge("e2", "gate", "end", null, "status == 'PASS'")),
                List.of(), "owner", "");
        WorkflowContext ctx = new WorkflowContext();
        NodeDispatcher dispatcher = (node, d, c, input) ->
                "gate".equals(node.id())
                        ? new NodeResult("gate: PASS", Map.of("gate_status", "PASS"), null)
                        : new NodeResult("ok", null, null);
        WorkflowStepProviderImpl provider = new WorkflowStepProviderImpl(def, dispatcher, WorkflowEventSink.none());

        provider.provideStep(1, ctx); // start
        provider.provideStep(2, ctx); // gate

        assertEquals("PASS", ctx.getState("lastStatus"));
    }

    @Test
    void unconditionalDefaultIsPreferredOverFirstConditionalEdge() {
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0.0", "draft",
                List.of(node("decision", "decision"), node("yes", "end"), node("fallback", "end")),
                List.of(new WorkflowDefinition.Edge("e1", "decision", "yes", null, "route == 'yes'"),
                        new WorkflowDefinition.Edge("e2", "decision", "fallback", null, null)),
                List.of(), "", "");
        WorkflowContext ctx = new WorkflowContext();
        ctx.setCurrentNodeId("decision");
        WorkflowStepProviderImpl provider = new WorkflowStepProviderImpl(def, null, WorkflowEventSink.none());

        ctx.setState("route", "no");
        assertEquals("fallback", provider.getNextNodeId(def, ctx));

        ctx.setState("route", "yes");
        assertEquals("yes", provider.getNextNodeId(def, ctx));
    }

    @Test
    void validEnvelopeIsAccepted() {
        WorkflowDefinition def = minimalDef();
        WorkflowContext ctx = new WorkflowContext();
        NodeDispatcher dispatcher = (node, d, c, input) ->
                new NodeResult("ok", validEnvelope(), "child-1");
        WorkflowStepProviderImpl provider = new WorkflowStepProviderImpl(def, dispatcher, WorkflowEventSink.none());

        StepResult result = provider.provideStep(1, ctx);

        assertInstanceOf(StepResult.Finished.class, result);
        assertNotNull(ctx.getNodeOutput("start"));
    }

    @Test
    void invalidEnvelopeFailsTheNode() {        WorkflowDefinition def = minimalDef();
        WorkflowContext ctx = new WorkflowContext();
        Map<String, Object> broken = new java.util.LinkedHashMap<>(validEnvelope());
        broken.remove("run_id");
        NodeDispatcher dispatcher = (node, d, c, input) ->
                new NodeResult("ok", broken, "child-1");
        WorkflowStepProviderImpl provider = new WorkflowStepProviderImpl(def, dispatcher, WorkflowEventSink.none());

        StepResult result = provider.provideStep(1, ctx);

        assertInstanceOf(StepResult.Failed.class, result);
        assertTrue(((StepResult.Failed) result).message().contains("run_id"));
    }

    @Test
    void partialResultIsNotValidatedAsEnvelope() {
        WorkflowDefinition def = minimalDef();
        WorkflowContext ctx = new WorkflowContext();
        NodeDispatcher dispatcher = (node, d, c, input) ->
                new NodeResult("ok", Map.of("status", "done", "files", List.of("a.java")), "child-1");
        WorkflowStepProviderImpl provider = new WorkflowStepProviderImpl(def, dispatcher, WorkflowEventSink.none());

        StepResult result = provider.provideStep(1, ctx);

        assertInstanceOf(StepResult.Finished.class, result);
    }

    @Test
    void singleConditionalEdgeMustMatchInsteadOfBeingIgnored() {
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0.0", "draft",
                List.of(node("start", "start"), node("end", "end")),
                List.of(new WorkflowDefinition.Edge("e1", "start", "end", null, "status == 'PASS'")),
                List.of(), "", "");
        WorkflowContext ctx = new WorkflowContext();
        ctx.setCurrentNodeId("start");
        WorkflowStepProviderImpl provider = new WorkflowStepProviderImpl(def, null, WorkflowEventSink.none());

        assertThrows(IllegalStateException.class, () -> provider.getNextNodeId(def, ctx));
    }

    @Test
    void conditionalEdgesWithoutDefaultFailInsteadOfTakingTheFirstEdge() {
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0.0", "draft",
                List.of(node("start", "start"), node("a", "end"), node("b", "end")),
                List.of(new WorkflowDefinition.Edge("e1", "start", "a", null, "status == 'A'"),
                        new WorkflowDefinition.Edge("e2", "start", "b", null, "status == 'B'")),
                List.of(), "", "");
        WorkflowContext ctx = new WorkflowContext();
        ctx.setCurrentNodeId("start");
        ctx.setState("lastStatus", "C");
        WorkflowStepProviderImpl provider = new WorkflowStepProviderImpl(def, null, WorkflowEventSink.none());

        assertThrows(IllegalStateException.class, () -> provider.getNextNodeId(def, ctx));
    }

    @Test
    void budgetExhaustionAbortsBeforeTheNodeRuns() {
        WorkflowDefinition def = minimalDef();
        WorkflowContext ctx = new WorkflowContext();
        // Two prior executions with a limit of two iterations left: the gate
        // must stop the run before dispatching the next node.
        ctx.setState("_nodeExecutionCounts", Map.of("n1", 2L));
        de.augmentia.qoc.workflowrunner.policy.ExecutionPolicy tight =
                new de.augmentia.qoc.workflowrunner.policy.ExecutionPolicy(
                        new de.augmentia.qoc.workflowrunner.policy.ExecutionPolicy.GlobalLimits(
                                2, 2400, 450000, 15.0, 120, 18),
                        Map.of(),
                        de.augmentia.qoc.workflowrunner.policy.ExecutionPolicy.RetryAndBackoff.defaults());
        boolean[] dispatched = {false};
        NodeDispatcher dispatcher = (node, d, c, input) -> {
            dispatched[0] = true;
            return new NodeResult("ok", Map.of());
        };
        WorkflowStepProviderImpl provider = new WorkflowStepProviderImpl(
                def, dispatcher, WorkflowEventSink.none(), 5,
                new WorkflowPolicyGate(tight));

        StepResult result = provider.provideStep(1, ctx);

        assertInstanceOf(StepResult.Failed.class, result);
        assertFalse(dispatched[0], "the node must not be dispatched once the budget is exhausted");
        assertTrue(((StepResult.Failed) result).message().contains("budget"));
    }

    @Test
    void completedNodeWithPolicyRejectionIsNotTreatedAsSuccess() {
        WorkflowDefinition def = minimalDef();
        WorkflowContext ctx = new WorkflowContext();
        NodeDispatcher dispatcher = (node, d, c, input) ->
                new NodeResult("blocked", Map.of("status", "BLOCKED"), null,
                        NodeResult.Status.COMPLETED, null, null, TokenCount.zero(),
                        de.augmentia.qoc.workflowrunner.model.GlobalStatus.POLICY_REJECTED,
                        null, "policy");
        WorkflowStepProviderImpl provider = new WorkflowStepProviderImpl(
                def, dispatcher, WorkflowEventSink.none());

        StepResult result = provider.provideStep(1, ctx);

        assertInstanceOf(StepResult.Failed.class, result);
    }

    @Test
    void repeatedFailureAbortsInsteadOfRetrying() {
        WorkflowDefinition def = minimalDef();
        WorkflowContext ctx = new WorkflowContext();
        NodeDispatcher dispatcher = (node, d, c, input) ->
                NodeResult.failed("ERR_COMPILE_API", "cannot find symbol");
        WorkflowStepProviderImpl provider = new WorkflowStepProviderImpl(
                def, dispatcher, WorkflowEventSink.none(), 5,
                new WorkflowPolicyGate(de.augmentia.qoc.workflowrunner.policy.ExecutionPolicy.defaults()));

        assertInstanceOf(StepResult.Failed.class, provider.provideStep(1, ctx));
        StepResult second = provider.provideStep(2, ctx);

        assertInstanceOf(StepResult.Failed.class, second);
        assertTrue(((StepResult.Failed) second).message().contains("Repeated identical failure"));
    }

    @Test
    void terminatedRunIsAbortedBeforeDispatch() {
        WorkflowDefinition def = minimalDef();
        WorkflowContext ctx = new WorkflowContext();
        boolean[] dispatched = {false};
        NodeDispatcher dispatcher = (node, d, c, input) -> {
            dispatched[0] = true;
            return new NodeResult("ok", Map.of());
        };
        WorkflowRunControl control = new WorkflowRunControl();
        control.register("run-1", "", "run-1");
        control.terminate("run-1");
        WorkflowStepProviderImpl provider = new WorkflowStepProviderImpl(
                def, dispatcher, WorkflowEventSink.none(), 5, null, "run-1", control);

        assertThrows(de.augmentia.oc.engine.core.error.Aborted.class,
                () -> provider.provideStep(1, ctx));
        assertFalse(dispatched[0], "a terminated run must not dispatch another node");
    }

    @Test
    void durableTerminationProbeAbortsBeforeDispatch() {
        WorkflowDefinition def = minimalDef();
        WorkflowContext ctx = new WorkflowContext();
        boolean[] dispatched = {false};
        NodeDispatcher dispatcher = (node, d, c, input) -> {
            dispatched[0] = true;
            return new NodeResult("ok", Map.of());
        };
        WorkflowRunControl control = new WorkflowRunControl();
        control.register("run-2", "", "run-2");
        WorkflowStepProviderImpl provider = new WorkflowStepProviderImpl(
                def, dispatcher, WorkflowEventSink.none(), 5, null, "run-2", control,
                runId -> true);

        assertThrows(de.augmentia.oc.engine.core.error.Aborted.class,
                () -> provider.provideStep(1, ctx));
        assertFalse(dispatched[0], "a run terminated on another instance must not dispatch");
    }

    private static WorkflowDefinition.Node node(String id, String type) {
        return new WorkflowDefinition.Node(id, type, new WorkflowDefinition.Point(0, 0),
                new WorkflowDefinition.NodeData(id, "", false, "human", 3, "",
                        List.of(), "all", null, List.of(), "", "", null, "", "", Map.of(), null));
    }

    private static Map<String, Object> validEnvelope() {
        Map<String, Object> budgets = new java.util.LinkedHashMap<>();
        budgets.put("current_workflow_iterations", 1);
        budgets.put("max_workflow_iterations", 8);
        budgets.put("tokens_used", 10);
        budgets.put("max_tokens", 450000);
        budgets.put("cost_usd_used", 0.0);
        budgets.put("max_cost_usd", 15.0);
        budgets.put("tool_calls_used", 1);
        budgets.put("max_tool_calls", 120);
        budgets.put("subagent_invocations_used", 0);
        budgets.put("max_subagent_invocations", 18);
        budgets.put("elapsed_seconds", 1);
        budgets.put("max_wall_clock_seconds", 2400);
        return Map.of(
                "schema_version", "1.0.0",
                "run_id", "run-abcdefgh",
                "timestamp_utc", "2026-11-23T10:00:00Z",
                "producer", "node_start",
                "status", "SUCCESS",
                "workflow_type", "wf_migration",
                "workspace", Map.of("path", "/tmp/ws"),
                "artifacts", List.of(),
                "budgets", budgets);
    }
}
