package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;

import java.util.Set;

/**
 * Registers only the neutral, generic node handlers that are part of the
 * workflow engine itself (agent, decision, start, hitl, subworkflow, fork,
 * join, loop, compact, guard, inject, classify, mcp_call, rest_call, end).
 *
 * <p>Factory-specific handlers (scaffolder, patch_applier, gates, governance,
 * intake, slicer, shared-asset-discovery, openrewrite) are contributed by
 * dedicated optional {@link NodeContributor} implementations that can be
 * enabled/disabled and loaded lazily via ServiceLoader.</p>
 */
public final class BuiltInNodeContributor implements NodeContributor {

    @Override
    public String contributorId() { return "built-in"; }

    @Override
    public String contributorDisplayName() { return "Built-in Nodes"; }

    @Override
    public Set<String> contributedNodeIds() {
        return Set.of(
                "agent", "agent_followup", "context_agent_executor", "decision", "start", "hitl",
                "subworkflow", "fork", "join", "loop", "compact", "guard", "inject",
                "classify", "mcp_call", "rest_call", "end",
                "node_workflow_plan_build", "node_workflow_persist"
        );
    }

    @Override
    public void register(NodeRegistry registry, NodeDispatcher dispatcher) {
        if (!(dispatcher instanceof DefaultNodeDispatcher d)) {
            throw new IllegalArgumentException(
                    "BuiltInNodeContributor requires a DefaultNodeDispatcher");
        }
        d.registerHandler("agent", d::handleAgent);
        d.registerHandler("agent_followup", d::handleAgentFollowUp);
        d.registerHandler("context_agent_executor", d::handleContextAgentExecutor);
        d.registerHandler("decision", d::handleDecision);
        d.registerHandler("start", d::handleStart);
        d.registerHandler("hitl", d::handleHitl);
        d.registerHandler("subworkflow", d::handleSubworkflow);
        d.registerHandler("fork", d::handleFork);
        d.registerHandler("join", d::handleJoin);
        d.registerHandler("loop", d::handleLoop);
        d.registerHandler("compact", d::handleCompactNode);
        d.registerHandler("guard", d::handleGuard);
        d.registerHandler("inject", d::handleInject);
        d.registerHandler("classify", d::handleClassify);
        d.registerHandler("mcp_call", d::handleMcpCall);
        d.registerHandler("rest_call", d::handleRestCall);
        d.registerHandler("node_workflow_plan_build", d::handleWorkflowPlanBuild);
        d.registerHandler("node_workflow_persist", d::handleWorkflowPersist);
        d.registerHandler("pattern_voting", d::handlePattern);
        d.registerHandler("supervisor", d::handleSupervisor);
        d.registerHandler("end", d::handleEnd);
    }
}
