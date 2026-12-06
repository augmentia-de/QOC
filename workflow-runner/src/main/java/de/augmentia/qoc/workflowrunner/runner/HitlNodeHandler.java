package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.oc.engine.runtime.QocEngine;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;

import java.util.LinkedHashMap;
import java.util.Map;

/** HITL gate handling (pause, resume decisions, deadlines), extracted from the dispatcher. */
final class HitlNodeHandler {

    private final QocEngine engine;
    private final String cacheKey;

    HitlNodeHandler(QocEngine engine, String cacheKey) {
        this.engine = engine;
        this.cacheKey = cacheKey;
    }

    private void upsertHumanTask(WorkflowDefinition.Node node, WorkflowDefinition def,
                                 String approvalId, String title, String assignee,
                                 java.time.Instant deadline) {
        if (engine == null || cacheKey == null || cacheKey.isBlank()) return;
        try {
            if (engine.humanTasks().findOpen(cacheKey, node.id()).isPresent()) return;
            de.augmentia.oc.engine.core.model.HumanTask task =
                    new de.augmentia.oc.engine.core.model.HumanTask(
                            approvalId, cacheKey, cacheKey, def.id(), node.id(), title, assignee,
                            de.augmentia.oc.engine.core.model.HumanTask.Status.OPEN,
                            engine.clock().now(), deadline == null ? java.time.Instant.EPOCH : deadline,
                            "", "", "api", java.time.Instant.EPOCH);
            engine.humanTasks().upsert(task);
            engine.hitlChannels().taskOpened(task);
        } catch (RuntimeException ignored) {
            // The journal remains authoritative; the read model must not block the pause.
        }
    }

    private void decideHumanTask(String approvalId, String decision, String feedback) {
        if (engine == null || approvalId == null || approvalId.isBlank()) return;
        try {
            if (engine.humanTasks().decide(approvalId, decision, feedback, engine.clock().now())) {
                engine.humanTasks().find(approvalId).ifPresent(
                        task -> engine.hitlChannels().taskDecided(task));
            }
        } catch (RuntimeException ignored) {
        }
    }

    private void expireHumanTask(String approvalId) {
        if (engine == null || approvalId == null || approvalId.isBlank()) return;
        try {
            if (engine.humanTasks().expire(approvalId, engine.clock().now())) {
                engine.humanTasks().find(approvalId).ifPresent(
                        task -> engine.hitlChannels().taskExpired(task));
            }
        } catch (RuntimeException ignored) {
        }
    }

    NodeResult handleHitl(WorkflowDefinition.Node node, WorkflowDefinition def,
                       WorkflowContext ctx, String input) {
        // HITL (SDW-08): suspend the run pending human approval, or resume
        // with a stored decision (approve / rework / rejected / continue).
        String runKey = (cacheKey == null || cacheKey.isBlank()) ? "" : cacheKey;
        String approvalId = "hitl:" + node.id() + ":" + runKey;
        String title = node.data() != null && node.data().title() != null
                ? node.data().title() : node.id();
        String assignee = node.data() != null ? node.data().assignee() : "human";
        java.time.Instant deadline = engine == null || node.data() == null
                ? null
                : HitlDeadline.resolve(node.data().extraFields(), engine.clock().now()).orElse(null);

        // A deadline is fail-closed: a late decision does not silently approve.
        if (deadline != null && engine != null
                && HitlDeadline.expired(deadline, engine.clock().now())) {
            Map<String, Object> timeout = new LinkedHashMap<>();
            timeout.put("status", "REJECTED");
            timeout.put("outcome", "REJECTED");
            timeout.put("approval", "expired");
            timeout.put("node", node.id());
            timeout.put("task_id", approvalId);
            timeout.put("deadline", deadline.toString());
            timeout.put("hitl_decision", "expired");
            ctx.setNodeOutput(node.id(), timeout);
            ctx.setState("status", "rejected");
            expireHumanTask(approvalId);
            return new NodeResult("hitl-timeout", timeout, null,
                    NodeResult.Status.FAILED, null, null,
                    de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.NON_RETRYABLE_FAILURE,
                    null, "HITL_TIMEOUT");
        }

        // Check if a decision was stored (resume path).
        Object decisionObj = ctx.getState("hitl_decision");
        String decision = decisionObj == null ? "" : String.valueOf(decisionObj).trim().toLowerCase();
        Object feedbackObj = ctx.getState("hitl_feedback");
        String feedback = feedbackObj == null ? "" : String.valueOf(feedbackObj).trim();

        if ("approve".equals(decision) || "approved".equals(decision)) {
            // Approved: continue along the outgoing edges.
            Map<String, Object> state = new LinkedHashMap<>();
            state.put("status", "APPROVED");
            state.put("outcome", "APPROVED");
            state.put("approval", "approved");
            state.put("node", node.id());
            state.put("task_id", approvalId);
            state.put("hitl_decision", "approved");
            state.put("hitl_feedback", feedback);
            ctx.setNodeOutput(node.id(), state);
            ctx.setState("rework_count", 0);
            decideHumanTask(approvalId, "approved", feedback);
            clearHitlDecision(ctx);
            return new NodeResult("approved", state);
        }

        if ("continue".equals(decision) || "next".equals(decision)
                || "resume".equals(decision) || "ack".equals(decision)
                || "acknowledge".equals(decision)) {
            // A continue gate (for example a file- or form-based gate) does
            // not impose a semantic route; the next node decides what to do.
            Map<String, Object> state = new LinkedHashMap<>();
            state.put("status", "CONTINUED");
            state.put("outcome", "CONTINUED");
            state.put("approval", "continued");
            state.put("node", node.id());
            state.put("task_id", approvalId);
            state.put("hitl_decision", "continued");
            state.put("hitl_feedback", feedback);
            ctx.setNodeOutput(node.id(), state);
            decideHumanTask(approvalId, "continued", feedback);
            clearHitlDecision(ctx);
            return new NodeResult("continued", state);
        }

        if ("rework".equals(decision)) {
            // Rework: route back to the configured target. Unknown node-data
            // properties are captured by NodeData.extraFields(), which is the
            // supported place for workflow-specific settings such as
            // `reworkTarget`.
            String reworkTarget = "";
            if (node.data() != null) {
                Object rt = node.data().extraFields().get("reworkTarget");
                if (rt == null) rt = node.data().extraFields().get("rework_target");
                if (rt != null) reworkTarget = String.valueOf(rt).trim();
            }
            if (reworkTarget.isBlank()) {
                Object stateTarget = ctx.getState("rework_target");
                reworkTarget = stateTarget == null ? "" : String.valueOf(stateTarget).trim();
            }

            // Track iteration count. effectiveMaxIterations() keeps the
            // historic default when the workflow omitted the value.
            int reworkCount = 0;
            Object rc = ctx.getState("rework_count");
            if (rc instanceof Number n) reworkCount = n.intValue();
            reworkCount++;
            ctx.setState("rework_count", reworkCount);

            int maxReworks = node.data() != null ? node.data().effectiveMaxIterations() : 3;
            if (maxReworks < 1) maxReworks = 1;
            if (reworkCount > maxReworks) {
                // Force approve if too many reworks.
                Map<String, Object> state = new LinkedHashMap<>();
                state.put("status", "APPROVED");
                state.put("outcome", "APPROVED");
                state.put("approval", "approved");
                state.put("node", node.id());
                state.put("task_id", approvalId);
                state.put("hitl_decision", "approved");
                state.put("hitl_feedback", "Max reworks (" + maxReworks + ") exceeded, forced approve");
                state.put("rework_count", reworkCount);
                ctx.setNodeOutput(node.id(), state);
                decideHumanTask(approvalId, "approved", "Max reworks exceeded");
                clearHitlDecision(ctx);
                return new NodeResult("approved", state);
            }

            Map<String, Object> state = new LinkedHashMap<>();
            state.put("status", "REWORK");
            state.put("outcome", "REWORK");
            state.put("approval", "rework");
            state.put("node", node.id());
            state.put("task_id", approvalId);
            state.put("hitl_decision", "rework");
            state.put("hitl_feedback", feedback);
            state.put("rework_target", reworkTarget);
            state.put("rework_count", reworkCount);
            ctx.setNodeOutput(node.id(), state);
            // Signal rework by setting status in context for edge condition evaluation.
            ctx.setState("status", "rework");
            decideHumanTask(approvalId, "rework", feedback);
            clearHitlDecision(ctx);
            return new NodeResult("rework", state);
        }

        if ("rejected".equals(decision) || "reject".equals(decision)
                || "deny".equals(decision) || "denied".equals(decision)
                || "stop".equals(decision)) {
            // Rejected: end the run, trigger spec rework.
            Map<String, Object> state = new LinkedHashMap<>();
            state.put("status", "REJECTED");
            state.put("outcome", "REJECTED");
            state.put("approval", "rejected");
            state.put("node", node.id());
            state.put("task_id", approvalId);
            state.put("hitl_decision", "rejected");
            state.put("hitl_feedback", feedback);
            state.put("spec_rework_required", true);
            state.put("rejection_feedback", feedback);
            ctx.setNodeOutput(node.id(), state);
            ctx.setState("status", "rejected");
            ctx.setState("spec_rework_required", true);
            ctx.setState("rejection_feedback", feedback);
            decideHumanTask(approvalId, "rejected", feedback);
            clearHitlDecision(ctx);
            return new NodeResult("rejected", state, null,
                    NodeResult.Status.FAILED, null, null,
                    de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.NON_RETRYABLE_FAILURE,
                    null, "HITL_REJECTED");
        }

        // No decision stored: pause for human approval.
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("approval", "pending");
        state.put("node", node.id());
        state.put("task_id", approvalId);
        state.put("title", title);
        state.put("assignee", assignee);
        if (deadline != null) state.put("deadline", deadline.toString());
        upsertHumanTask(node, def, approvalId, title, assignee, deadline);
        ctx.setNodeOutput(node.id(), state);
        return NodeResult.paused(approvalId, state);
    }

    /**
     * Clears a consumed decision so a later visit to the same HITL node in the
     * same run pauses again instead of silently reusing the old answer.
     */
    private static void clearHitlDecision(WorkflowContext ctx) {
        ctx.setState("hitl_decision", null);
        ctx.setState("hitl_feedback", null);
    }

}
