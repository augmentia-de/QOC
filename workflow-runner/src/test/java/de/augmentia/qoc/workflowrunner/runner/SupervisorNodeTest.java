package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.port.runtime.Supervisor;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SupervisorNodeTest {

    private static WorkflowDefinition.Node node(Map<String, Object> args) {
        WorkflowDefinition.NodeData data = new WorkflowDefinition.NodeData(
                "title", "", false, "human", 0, "", List.of(), "", null, List.of(),
                "", "", null, "", "", args, null);
        return new WorkflowDefinition.Node("n1", "supervisor", new WorkflowDefinition.Point(0, 0), data);
    }

    private static WorkflowDefinition workflow(WorkflowDefinition.Node node) {
        return new WorkflowDefinition("wf", "W", "1.0.0", "draft", List.of(node),
                List.of(), List.of(), "", "");
    }

    private static DefaultNodeDispatcher dispatcher() {
        return new DefaultNodeDispatcher(null, null, null, null, Principal.anonymous(),
                null, "start", null, "", List.of());
    }

    @Test
    void finishedSupervisorProducesNodeOutput() {
        DefaultNodeDispatcher dispatcher = dispatcher();
        dispatcher.registerSupervisor("fake", (plan, state) -> Supervisor.Decision.done("summary"));
        WorkflowDefinition.Node node = node(Map.of(
                "supervisor", "fake", "agents", List.of("a"), "goal", "do the thing"));

        NodeResult result = dispatcher.dispatch(node, workflow(node), new WorkflowContext(), "input");

        assertThat(result.status()).isEqualTo(NodeResult.Status.COMPLETED);
        assertThat(result.text()).isEqualTo("summary");
        assertThat(result.get("finished")).isEqualTo(true);
        assertThat(result.get("stopReason")).isEqualTo("supervisor-finished");
    }

    @Test
    void singleRegisteredSupervisorIsUsedWhenNameIsMissing() {
        DefaultNodeDispatcher dispatcher = dispatcher();
        dispatcher.registerSupervisor("only", (plan, state) -> Supervisor.Decision.done("ok"));
        WorkflowDefinition.Node node = node(Map.of("agents", List.of("a")));

        NodeResult result = dispatcher.dispatch(node, workflow(node), new WorkflowContext(), "input");

        assertThat(result.status()).isEqualTo(NodeResult.Status.COMPLETED);
        assertThat(result.text()).isEqualTo("ok");
    }

    @Test
    void unknownSupervisorFails() {
        WorkflowDefinition.Node node = node(Map.of(
                "supervisor", "missing", "agents", List.of("a")));

        NodeResult result = dispatcher().dispatch(node, workflow(node), new WorkflowContext(), "input");

        assertThat(result.status()).isEqualTo(NodeResult.Status.FAILED);
        assertThat(result.text()).contains("Unknown or unavailable supervisor");
    }

    @Test
    void missingAgentsFails() {
        DefaultNodeDispatcher dispatcher = dispatcher();
        dispatcher.registerSupervisor("fake", (plan, state) -> Supervisor.Decision.done("x"));
        WorkflowDefinition.Node node = node(Map.of("supervisor", "fake", "agents", List.of()));

        NodeResult result = dispatcher.dispatch(node, workflow(node), new WorkflowContext(), "input");

        assertThat(result.status()).isEqualTo(NodeResult.Status.FAILED);
        assertThat(result.text()).contains("agents");
    }
}
