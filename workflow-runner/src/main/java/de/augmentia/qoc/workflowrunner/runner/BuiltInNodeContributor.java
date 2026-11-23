package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.qoc.workflowrunner.factory.gate.GateNodeContributor;
import de.augmentia.qoc.workflowrunner.factory.governance.GovernanceDeliveryNodeContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;

/**
 * Registers the built-in node handlers.
 *
 * <p>This is the first contributor applied by {@link DefaultNodeDispatcher}.
 * It covers every node type that is part of the workflow engine itself. The
 * deterministic factory node types are included as aliases of their
 * implementation handlers ({@code patch_applier}/{@code node_patch_applier},
 * and so on).</p>
 *
 * <p>External contributors are applied afterwards and may intentionally
 * override a built-in handler.</p>
 */
public final class BuiltInNodeContributor implements NodeContributor {

    @Override
    public void register(NodeRegistry registry, NodeDispatcher dispatcher) {
        if (!(dispatcher instanceof DefaultNodeDispatcher d)) {
            throw new IllegalArgumentException(
                    "BuiltInNodeContributor requires a DefaultNodeDispatcher");
        }
        d.registerHandler("agent", d::handleAgent);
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
        d.registerHandler("patch_applier", d::handlePatchApplier);
        d.registerHandler("node_patch_applier", d::handlePatchApplier);
        d.registerHandler("test_integrity_snapshot", d::handleTestIntegritySnapshot);
        d.registerHandler("node_test_integrity_snapshot", d::handleTestIntegritySnapshot);
        d.registerHandler("deterministic_scaffolder", d::handleScaffolder);
        d.registerHandler("node_deterministic_scaffolder", d::handleScaffolder);
        d.registerHandler("end", d::handleEnd);

        // 6-stage verification gate nodes (Plan 3).
        new GateNodeContributor().register(registry, dispatcher);

        // Governance & delivery nodes (Plan 4).
        new GovernanceDeliveryNodeContributor().register(registry, dispatcher);
    }
}
