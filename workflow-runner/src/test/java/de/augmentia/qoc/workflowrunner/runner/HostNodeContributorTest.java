package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalog;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class HostNodeContributorTest {

    @Test
    void hostContributorIsRegisteredAndReceivesCallContext() {
        AtomicReference<NodeCallContext> seen = new AtomicReference<>();
        NodeContributor contributor = new NodeContributor() {
            @Override
            public String contributorId() {
                return "probe";
            }

            @Override
            public Set<String> contributedNodeIds() {
                return Set.of("probe_node");
            }

            @Override
            public void register(NodeRegistry registry, NodeDispatcher dispatcher) {
                dispatcher.registerHandler("probe_node", new NodeHandler() {
                    @Override
                    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                                             WorkflowContext ctx, String input) {
                        return new NodeResult("no-context", java.util.Map.of());
                    }

                    @Override
                    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                                             WorkflowContext ctx, String input, NodeCallContext call) {
                        seen.set(call);
                        return new NodeResult("ok", java.util.Map.of("node", node.id()));
                    }
                });
            }
        };
        DefaultNodeDispatcher dispatcher = new DefaultNodeDispatcher(null, null, null, null,
                Principal.anonymous(), "ses_" + "a".repeat(32), "start",
                NodeTypeCatalog.empty(), "run-7", List.of(contributor));
        WorkflowDefinition.NodeData data = new WorkflowDefinition.NodeData(
                "Probe", "", false, "human", 3, "", List.of(), "all", null, List.of(),
                "", "", null, "", "", java.util.Map.of(), null);
        NodeResult result = dispatcher.dispatch(
                new WorkflowDefinition.Node("p", "probe_node", new WorkflowDefinition.Point(0, 0), data),
                null, new WorkflowContext(), "");
        assertThat(result.text()).isEqualTo("ok");
        assertThat(seen.get().idempotencyKey()).isEqualTo("run:run-7:p");
    }

    @Test
    void knownHandlerTypesIncludesHostContributors() {
        NodeContributor contributor = new NodeContributor() {
            @Override
            public void register(NodeRegistry registry, NodeDispatcher dispatcher) {
                dispatcher.registerHandler("host_only", (node, def, ctx, input) ->
                        new NodeResult("ok", java.util.Map.of()));
            }
        };
        assertThat(DefaultNodeDispatcher.knownHandlerTypes(List.of(contributor)))
                .contains("host_only");
    }

    @Test
    void disabledContributorRegistersNothing() {
        NodeContributor contributor = new NodeContributor() {
            @Override
            public boolean enabled() {
                return false;
            }

            @Override
            public void register(NodeRegistry registry, NodeDispatcher dispatcher) {
                dispatcher.registerHandler("never", (node, def, ctx, input) ->
                        new NodeResult("no", java.util.Map.of()));
            }
        };
        DefaultNodeDispatcher dispatcher = new DefaultNodeDispatcher(null, null, null, null,
                Principal.anonymous(), null, "start", NodeTypeCatalog.empty(), "", List.of(contributor));
        assertThat(dispatcher.registeredNodeTypes()).doesNotContain("never");
    }

    @Test
    void legacyHandlerStillWorksThroughDefaultOverload() {
        NodeContributor contributor = new NodeContributor() {
            @Override
            public void register(NodeRegistry registry, NodeDispatcher dispatcher) {
                dispatcher.registerHandler("legacy", (node, def, ctx, input) ->
                        new NodeResult("legacy", java.util.Map.of()));
            }
        };
        DefaultNodeDispatcher dispatcher = new DefaultNodeDispatcher(null, null, null, null,
                Principal.anonymous(), null, "start", NodeTypeCatalog.empty(), "", List.of(contributor));
        WorkflowDefinition.NodeData data = new WorkflowDefinition.NodeData(
                "L", "", false, "human", 3, "", List.of(), "all", null, List.of(),
                "", "", null, "", "", java.util.Map.of(), null);
        assertThat(dispatcher.dispatch(new WorkflowDefinition.Node("l", "legacy",
                new WorkflowDefinition.Point(0, 0), data), null, new WorkflowContext(), "").text())
                .isEqualTo("legacy");
    }
}
