package de.augmentia.qoc.workflowrunner.runner;


import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import de.augmentia.oc.engine.core.error.Aborted;
import de.augmentia.oc.engine.core.model.FinishReason;
import de.augmentia.oc.engine.core.model.SessionError;
import de.augmentia.oc.engine.core.model.TokenCount;
import de.augmentia.oc.engine.runtime.step.StepResult;
import de.augmentia.oc.engine.runtime.workflow.WorkflowStepProvider;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Implements WorkflowStepProvider for the workflow-runner module.
 * Uses getNextStep logic to navigate the React-Flow graph and produce
 * StepResult.Finished with subagentTool calls.
 *
 * <p>The provider emits {@link WorkflowEventSink} events around every node.
 * It advances {@link WorkflowContext#getCurrentNodeId()} only after a node
 * succeeded, so a retry or restart re-executes exactly the interrupted node.</p>
 */
public class WorkflowStepProviderImpl implements WorkflowStepProvider {

    private static final Logger LOG = LoggerFactory.getLogger(WorkflowStepProviderImpl.class);


    private final WorkflowDefinition def;
    private final NodeDispatcher dispatcher;
    private final WorkflowEventSink sink;
    private final Map<String, Integer> attempts = new HashMap<>();
    private final int maxNodeRepetitions;
    private final WorkflowPolicyGate policyGate;
    private final String runId;
    private final WorkflowRunControl runControl;
    private final RunTerminationProbe terminationProbe;
    private long lastProbeAt;
    private boolean lastProbeResult;

    public WorkflowStepProviderImpl(WorkflowDefinition def, NodeDispatcher dispatcher) {
        this(def, dispatcher, WorkflowEventSink.none(), 5);
    }

    public WorkflowStepProviderImpl(WorkflowDefinition def, NodeDispatcher dispatcher,
                                    WorkflowEventSink sink) {
        this(def, dispatcher, sink, 5);
    }

    public WorkflowStepProviderImpl(WorkflowDefinition def, NodeDispatcher dispatcher,
                                    WorkflowEventSink sink, int maxNodeRepetitions) {
        this(def, dispatcher, sink, maxNodeRepetitions, null);
    }

    /**
     * @param policyGate execution-policy gate evaluated before every node, or
     *                   {@code null} to run without budget/fingerprint checks
     */
    public WorkflowStepProviderImpl(WorkflowDefinition def, NodeDispatcher dispatcher,
                                    WorkflowEventSink sink, int maxNodeRepetitions,
                                    WorkflowPolicyGate policyGate) {
        this(def, dispatcher, sink, maxNodeRepetitions, policyGate, null, null);
    }

    /**
     * @param runId       the run/session ID used for cooperative termination
     * @param runControl  process-local run registry; may be {@code null}
     */
    public WorkflowStepProviderImpl(WorkflowDefinition def, NodeDispatcher dispatcher,
                                    WorkflowEventSink sink, int maxNodeRepetitions,
                                    WorkflowPolicyGate policyGate,
                                    String runId, WorkflowRunControl runControl) {
        this(def, dispatcher, sink, maxNodeRepetitions, policyGate, runId, runControl,
                RunTerminationProbe.NONE);
    }

    /**
     * @param terminationProbe durable termination lookup for runs owned by
     *                         another instance; may be {@link RunTerminationProbe#NONE}
     */
    public WorkflowStepProviderImpl(WorkflowDefinition def, NodeDispatcher dispatcher,
                                    WorkflowEventSink sink, int maxNodeRepetitions,
                                    WorkflowPolicyGate policyGate,
                                    String runId, WorkflowRunControl runControl,
                                    RunTerminationProbe terminationProbe) {
        this.def = def;
        this.dispatcher = dispatcher;
        this.sink = sink == null ? WorkflowEventSink.none() : sink;
        this.maxNodeRepetitions = Math.max(1, maxNodeRepetitions);
        this.policyGate = policyGate;
        this.runId = runId;
        this.runControl = runControl;
        this.terminationProbe = terminationProbe == null ? RunTerminationProbe.NONE : terminationProbe;
    }

    /**
     * Process-local termination is authoritative; the durable probe covers a
     * terminate request handled by another instance. The one-second cache
     * keeps the per-node journal read off the hot path.
     */
    private boolean isTerminated() {
        if (runControl != null && runId != null && !runId.isBlank()
                && runControl.isTerminated(runId)) {
            return true;
        }
        if (runId == null || runId.isBlank()) return false;
        long now = System.currentTimeMillis();
        if (now - lastProbeAt < 1000L) return lastProbeResult;
        lastProbeAt = now;
        lastProbeResult = terminationProbe.isTerminated(runId);
        return lastProbeResult;
    }

    @Override
    public StepResult provideStep(int stepNo, de.augmentia.oc.engine.runtime.workflow.WorkflowStepContext workflowContext) {
        LOG.debug("provideStep: stepNo={}, currentNode={}", stepNo, ((WorkflowContext) workflowContext).getCurrentNodeId());
        LOG.debug("provideStep: workflowContext={}", ((WorkflowContext) workflowContext).getWorkflowState());
        WorkflowContext ctx = (WorkflowContext) workflowContext;

        // Cooperative termination: checked before any further node is
        // dispatched. Thread interrupts are only a fast path for blocking I/O
        // and may be swallowed by a provider or tool.
        if (isTerminated()) {
            throw new Aborted("workflow run terminated: " + runId);
        }
        if (Thread.currentThread().isInterrupted()) {
            throw new Aborted("workflow run interrupted");
        }

        String nodeId = getNextNodeId(def, ctx);
        if ("DONE".equals(nodeId) || nodeId == null) {
            return new StepResult.WorkflowDone();
        }

        // Dynamic state-machine override.
        String override = (String) ctx.getState("nextNode");
        if (override != null && !override.isBlank()) {
            ctx.setState("nextNode", null);
            if ("DONE".equalsIgnoreCase(override)) {
                return new StepResult.WorkflowDone();
            }
            nodeId = override;
        }

        // Execution policy (Plan 0.4): budget and repeated-failure guard run
        // before the node, so an exhausted run stops instead of starting work
        // it will not be allowed to finish.
        WorkflowPolicyGate.Verdict budget = policyGate == null
                ? WorkflowPolicyGate.Verdict.CONTINUE
                : policyGate.checkBudget(ctx);
        if (budget == WorkflowPolicyGate.Verdict.ABORT_BUDGET) {
            String message = "Execution budget exceeded before node '" + nodeId
                    + "' (policy: global_limits)";
            LOG.warn(message);
            sink.nodeFailed(nodeId, new de.augmentia.oc.engine.core.model.SessionError.Unknown(
                    "workflow-budget-exceeded", message), 1);
            return new StepResult.Failed(
                    new de.augmentia.oc.engine.core.contract.provider.FailureKind.InvalidOutput(
                            de.augmentia.oc.engine.core.contract.provider.InvalidOutputClassification.UNKNOWN),
                    message);
        }

        // Circuit-Breaker: endlose Wiederholungen derselben Node abbrechen.
        int repetitions = ctx.recordNodeExecution(nodeId);
        if (repetitions > maxNodeRepetitions) {
            LOG.warn("Circuit breaker tripped for node {} after {} executions (limit {})", nodeId, repetitions, maxNodeRepetitions);
            sink.nodeFailed(nodeId, new de.augmentia.oc.engine.core.model.SessionError.Unknown(
                    "workflow-circuit-breaker",
                    "Node '" + nodeId + "' executed " + repetitions + " times; aborting to prevent an infinite loop"),
                    repetitions);
            return new StepResult.Failed(
                    new de.augmentia.oc.engine.core.contract.provider.FailureKind.InvalidOutput(
                            de.augmentia.oc.engine.core.contract.provider.InvalidOutputClassification.UNKNOWN),
                    "Circuit breaker: node '" + nodeId + "' repeated " + repetitions + " times");
        }

        WorkflowDefinition.Node node = findNode(def, nodeId);
        if (node == null) {
            SessionError error = new SessionError.Unknown("workflow-node", "Node not found: " + nodeId);
            sink.nodeFailed(nodeId, error, 1);
            return new StepResult.Failed(
                    new de.augmentia.oc.engine.core.contract.provider.FailureKind.InvalidOutput(
                            de.augmentia.oc.engine.core.contract.provider.InvalidOutputClassification.UNKNOWN),
                    "Node not found: " + nodeId);
        }

        int attempt = attempts.merge(nodeId, 1, Integer::sum);
        sink.nodeStarted(nodeId, attempt);

        Map<String, Object> before = new LinkedHashMap<>(ctx.getWorkflowState());
        try {
            NodeResult result = dispatcher.dispatch(node, def, ctx,
                    ctx.getState("lastResult") != null ? ctx.getState("lastResult").toString() : "");

            // A terminate request may arrive while the node is running. Do not
            // publish a completion or advance the graph for a terminated run.
            if (isTerminated()) {
                throw new Aborted("workflow run terminated: " + runId);
            }

            // HITL pause (SDW-08): suspend before completing the node, so the
            // resume re-enters exactly this node. Supports both signalling
            // styles (Status.PAUSED and pauseRequested()).
            if (result.status() == NodeResult.Status.PAUSED || result.pauseRequested()) {
                attempts.remove(nodeId);
                // A pause is not a completed visit. Roll the counter back so
                // the resumed dispatch does not consume the circuit-breaker
                // budget twice for the same human gate.
                ctx.rollbackNodeExecution(nodeId);
                String outputText = result.text() == null ? "" : result.text();
                sink.nodeCompleted(nodeId, "PAUSED", outputText, result.structured(),
                        result.sessionId(), delta(before, ctx.getWorkflowState()));
                List<de.augmentia.oc.engine.core.contract.provider.ModelEvent> events = new ArrayList<>();
                events.add(new de.augmentia.oc.engine.core.contract.provider.ModelEvent.TextDelta(outputText, outputText));
                return new StepResult.Paused(
                        result.approvalId() == null || result.approvalId().isBlank()
                                ? "hitl:" + nodeId : result.approvalId(),
                        result.approvalUrl() == null ? "" : result.approvalUrl());
            }
            if (result.status() == NodeResult.Status.COMPLETED && !isSuccess(result.globalStatus())) {
                String message = "Node '" + nodeId + "' returned non-success status "
                        + result.globalStatus() + ": " + result.text();
                sink.nodeFailed(nodeId, new de.augmentia.oc.engine.core.model.SessionError.Unknown(
                        "workflow-node-status", message), attempt);
                boolean nonRetryable = result.globalStatus() == de.augmentia.qoc.workflowrunner.model.GlobalStatus.POLICY_REJECTED
                        || result.globalStatus() == de.augmentia.qoc.workflowrunner.model.GlobalStatus.NON_RETRYABLE_FAILURE
                        || result.globalStatus() == de.augmentia.qoc.workflowrunner.model.GlobalStatus.CANCELLED;
                de.augmentia.oc.engine.core.contract.provider.FailureKind failureKind = nonRetryable
                        ? new de.augmentia.oc.engine.core.contract.provider.FailureKind.InvalidRequest(
                                de.augmentia.oc.engine.core.contract.provider.InvalidRequestClassification.OTHER)
                        : new de.augmentia.oc.engine.core.contract.provider.FailureKind.InvalidOutput(
                                de.augmentia.oc.engine.core.contract.provider.InvalidOutputClassification.UNKNOWN);
                return new StepResult.Failed(failureKind, message);
            }
            if (result.status() == NodeResult.Status.FAILED) {
                String failureText = result.text().isBlank() ? "node failed" : result.text();
                // Repeated-failure guard (Plan 0.4): the same normalized failure
                // signature in a row means retrying, so the run stops and asks
                // for input instead of burning the remaining budget.
                WorkflowPolicyGate.Verdict repeat = policyGate == null
                        ? WorkflowPolicyGate.Verdict.CONTINUE
                        : policyGate.recordFailure(ctx, nodeId,
                                result.errorCode() == null ? null : result.errorCode().name(),
                                result.errorFingerprint().isBlank() ? failureText : result.errorFingerprint());
                if (repeat == WorkflowPolicyGate.Verdict.ABORT_REPEATED_FAILURE) {
                    String message = "Repeated identical failure at node '" + nodeId
                            + "'; aborting to ask for input: " + failureText;
                    LOG.warn(message);
                    sink.nodeFailed(nodeId, new de.augmentia.oc.engine.core.model.SessionError.Unknown(
                            "workflow-repeated-failure", message), attempt);
                    return new StepResult.Failed(
                            new de.augmentia.oc.engine.core.contract.provider.FailureKind.InvalidOutput(
                                    de.augmentia.oc.engine.core.contract.provider.InvalidOutputClassification.UNKNOWN),
                            message);
                }
                SessionError error = new SessionError.Unknown("workflow-node", failureText);
                sink.nodeFailed(nodeId, error, attempt);
                // A node that explicitly reports a non-retryable failure (for
                // example a rejected HITL gate) must not be retried. The
                // engine's InvalidOutput bucket is retryable, so map it to a
                // permanent InvalidRequest instead.
                de.augmentia.oc.engine.core.contract.provider.FailureKind failureKind =
                        result.globalStatus() == de.augmentia.qoc.workflowrunner.model.GlobalStatus.NON_RETRYABLE_FAILURE
                                ? new de.augmentia.oc.engine.core.contract.provider.FailureKind.InvalidRequest(
                                        de.augmentia.oc.engine.core.contract.provider.InvalidRequestClassification.OTHER)
                                : new de.augmentia.oc.engine.core.contract.provider.FailureKind.InvalidOutput(
                                        de.augmentia.oc.engine.core.contract.provider.InvalidOutputClassification.UNKNOWN);
                return new StepResult.Failed(
                        failureKind,
                        result.text().isBlank() ? "Node failed: " + nodeId : "Node failed: " + nodeId + ": " + result.text());
            }

            Object output = (result.structured() != null && !result.structured().isEmpty())
                    ? WorkflowValues.canonical(result.structured())
                    : result.text();
            // Unify status/outcome: if a node/agent emits "outcome" but no
            // "status", mirror outcome into status so edge conditions of the
            // form `status == 'X'` resolve against the actual result.
            if (output instanceof Map<?, ?> m) {
                Map<String, Object> mm = (Map<String, Object>) output;
                if (!mm.containsKey("status") && mm.containsKey("outcome")) {
                    mm.put("status", mm.get("outcome"));
                }
                if (!mm.containsKey("outcome") && mm.containsKey("status")) {
                    mm.put("outcome", mm.get("status"));
                }
                // Gate nodes emit gate_status; mirror into status/outcome for routing.
                if (!mm.containsKey("status") && mm.containsKey("gate_status")) {
                    mm.put("status", mm.get("gate_status"));
                    if (!mm.containsKey("outcome")) mm.put("outcome", mm.get("gate_status"));
                }
            }

            // Envelope handoff validation (Plan 0.3): a node that emits a full
            // workflow envelope (it declares schema_version/workflow_type) must
            // satisfy the envelope schema before its values are piped on.
            // Nodes that only emit a partial result are unaffected.
            if (result.structured() != null && isEnvelope(result.structured())) {
                de.augmentia.qoc.workflowrunner.validation.WorkflowEnvelopeValidator
                        .validate(WorkflowValues.canonicalMap(result.structured()));
            }

            ctx.setNodeOutput(nodeId, output);
            // End nodes expose the last node's structured output as the
            // workflow result; keep it in state so they do not depend on the
            // agent-only lastStructuredResult.
            ctx.setState("_lastNodeOutput", output);
            ctx.setState("lastResult", result.text());
            Object statusVal = null;
            Object outcomeVal = null;
            // Read from the canonical output after the status/outcome/gate_status
            // mirroring above. Reading result.structured() missed the mirror,
            // so gate nodes left lastStatus at the previous agent outcome and
            // every `status == 'PASS'` edge evaluated against stale data.
            if (output instanceof Map<?, ?> om) {
                if (om.containsKey("status")) statusVal = om.get("status");
                if (om.containsKey("outcome")) outcomeVal = om.get("outcome");
            }
            if (statusVal == null) statusVal = outcomeVal;
            if (statusVal == null && result.text() != null) {
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("(?i)(?:status|outcome)\\s*:\\s*([A-Za-z_]+)")
                        .matcher(result.text());
                if (m.find()) statusVal = m.group(1).toUpperCase(java.util.Locale.ROOT);
            }
            if (statusVal != null) ctx.setState("lastStatus", statusVal);
            if (outcomeVal != null) ctx.setState("lastOutcome", outcomeVal);
            else if (statusVal != null) ctx.setState("lastOutcome", statusVal);
            ctx.setCurrentNodeId(nodeId);
            if (policyGate != null) policyGate.recordSuccess(ctx);

            Map<String, Object> delta = delta(before, ctx.getWorkflowState());
            String outputText = result.text() == null ? "" : result.text();
            sink.nodeCompleted(nodeId, "COMPLETED", outputText, output, result.sessionId(), delta);
            attempts.remove(nodeId);

            List<de.augmentia.oc.engine.core.contract.provider.ModelEvent> events = new ArrayList<>();
            events.add(new de.augmentia.oc.engine.core.contract.provider.ModelEvent.TextDelta(outputText, outputText));

            return new StepResult.Finished(
                    FinishReason.NORMAL, result.usage(), events, List.of());
        } catch (Aborted e) {
            // Deliberate stop: never convert it into a node failure.
            throw e;
        } catch (RuntimeException e) {
            SessionError error = new SessionError.Unknown("workflow-node", e.getMessage());
            sink.nodeFailed(nodeId, error, attempt);
            return new StepResult.Failed(
                    new de.augmentia.oc.engine.core.contract.provider.FailureKind.InvalidOutput(
                            de.augmentia.oc.engine.core.contract.provider.InvalidOutputClassification.UNKNOWN),
                    "Node failed: " + nodeId + ": " + e.getMessage());
        }
    }

    /**
     * Returns the next node without mutating the context. The caller advances
     * the position only after the node succeeded.
     */
    public String getNextNodeId(WorkflowDefinition def, WorkflowContext ctx) {
        LOG.debug("getNextNodeId: currentNode={}", ctx.getCurrentNodeId());
        String currentId = ctx.getCurrentNodeId();

        if (currentId == null) {
            return findStartNode(def);
        }

        List<WorkflowDefinition.Edge> outgoing = new ArrayList<>();
        for (WorkflowDefinition.Edge e : def.edges()) {
            if (e.source().equals(currentId)) outgoing.add(e);
        }

        if (outgoing.isEmpty()) { LOG.debug("No outgoing edges -> DONE"); return "DONE"; }

        if (outgoing.size() == 1) {
            WorkflowDefinition.Edge only = outgoing.get(0);
            if (only.condition() == null || only.condition().isBlank()) {
                return only.target();
            }
            if (ConditionEvaluator.matches(only.condition(), ctx)) {
                return only.target();
            }
            throw new IllegalStateException("Conditional edge '" + currentId + "' -> '"
                    + only.target() + "' did not match and has no explicit default");
        }

        for (WorkflowDefinition.Edge e : outgoing) {
            if (e.condition() != null && !e.condition().isBlank()
                    && ConditionEvaluator.matches(e.condition(), ctx)) {
                return e.target();
            }
        }

        // No condition matched. Prefer an explicit unconditional default edge;
        // older definitions commonly declare conditional branches first and the
        // catch-all branch last. Falling back to the first edge would route those
        // graphs into the first branch instead of their default.
        for (WorkflowDefinition.Edge e : outgoing) {
            if (e.condition() == null || e.condition().isBlank()) {
                return e.target();
            }
        }

        throw new IllegalStateException("No outgoing edge of node '" + currentId
                + "' matched and no unconditional default edge exists");
    }

    /**
     * A structured node output is treated as a workflow envelope when it carries
     * the envelope discriminator fields. Partial results (the common case) are
     * not validated against the envelope schema.
     */
    private static boolean isSuccess(de.augmentia.qoc.workflowrunner.model.GlobalStatus status) {
        return status == de.augmentia.qoc.workflowrunner.model.GlobalStatus.SUCCESS
                || status == de.augmentia.qoc.workflowrunner.model.GlobalStatus.SUCCESS_WITH_CHANGES
                || status == de.augmentia.qoc.workflowrunner.model.GlobalStatus.SUCCESS_NO_CHANGES;
    }

    private static boolean isEnvelope(Map<String, Object> structured) {
        return structured.containsKey("workflow_type") || structured.containsKey("schema_version");
    }

    private Map<String, Object> delta(Map<String, Object> before, Map<String, Object> after) {
        Map<String, Object> delta = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : after.entrySet()) {
            if (!Objects.equals(before.get(entry.getKey()), entry.getValue())) {
                delta.put(entry.getKey(), entry.getValue());
            }
        }
        return delta;
    }

    private String findStartNode(WorkflowDefinition def) {
        java.util.Set<String> targets = new java.util.HashSet<>();
        for (WorkflowDefinition.Edge e : def.edges()) targets.add(e.target());
        for (WorkflowDefinition.Node n : def.nodes()) {
            if (!targets.contains(n.id())) return n.id();
        }
        return def.nodes().isEmpty() ? null : def.nodes().get(0).id();
    }

    private WorkflowDefinition.Node findNode(WorkflowDefinition def, String id) {
        for (WorkflowDefinition.Node n : def.nodes()) {
            if (n.id().equals(id)) return n;
        }
        return null;
    }
}
