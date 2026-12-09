package de.augmentia.qoc.workflowspring;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatcher;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;
import org.junit.jupiter.api.Test;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.ai.agent.RunException;
import org.springframework.ai.agent.RunIdentification;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SpringGraphBridgeTest {

    private final List<String> executed = new ArrayList<>();

    private NodeDispatcher dispatcher() {
        return (node, definition, context, input) -> {
            executed.add(node.id());
            return switch (node.type()) {
                case "hitl" -> NodeResult.paused("approval-1", "http://approve");
                case "fail" -> NodeResult.failed("E_NODE", "boom");
                default -> new NodeResult("out-" + node.id(), Map.of("node", node.id()));
            };
        };
    }

    @Test
    void walksTheGraphInEdgeOrderAndReturnsTheLastOutput() {
        WorkflowDefinition definition = workflow(List.of(
                node("s0", "start"), node("a", "agent"), node("b", "gate"), node("c", "delivery")),
                List.of(edge("s0", "a", ""), edge("a", "b", ""), edge("b", "c", "")));
        WorkflowContext workflowContext = new WorkflowContext();

        String output = bridge(definition, workflowContext).run("input", context());

        assertThat(output).isEqualTo("out-c");
        assertThat(executed).containsExactly("s0", "a", "b", "c");
        assertThat(workflowContext.getNodeOutput("b")).isEqualTo(Map.of("node", "b"));
    }

    @Test
    void conditionalEdgesUseTheQocConditionLanguage() {
        WorkflowDefinition definition = workflow(List.of(
                node("s0", "start"), node("a", "agent"), node("b", "gate")),
                List.of(edge("s0", "a", ""),
                        edge("a", "b", "state.route == 'go'"),
                        edge("a", "b", "state.route == 'stop'")));
        WorkflowContext workflowContext = new WorkflowContext();
        workflowContext.setState("route", "stop");

        bridge(definition, workflowContext).run("input", context());

        assertThat(executed).containsExactly("s0", "a", "b");
    }

    @Test
    void aPausedNodeInterruptsTheRun() {
        WorkflowDefinition definition = workflow(List.of(node("s0", "start"), node("h", "hitl")),
                List.of(edge("s0", "h", "")));

        assertThatThrownBy(() -> bridge(definition, new WorkflowContext()).run("input", context()))
                .isInstanceOf(InteractionRequiredException.class)
                .satisfies(error -> assertThat(((InteractionRequiredException) error).getPayload())
                        .isEqualTo(new NodeHandlerNodeAdapter.PausedNode("h", "approval-1", "http://approve")));
    }

    @Test
    void aFailedNodeFailsTheRun() {
        WorkflowDefinition definition = workflow(List.of(node("s0", "start"), node("f", "fail")),
                List.of(edge("s0", "f", "")));

        assertThatThrownBy(() -> bridge(definition, new WorkflowContext()).run("input", context()))
                .isInstanceOf(RunException.class)
                .hasMessageContaining("boom");
    }

    @Test
    void entryIsTheStartNodeOrTheFirstNodeWithoutIncomingEdges() {
        WorkflowDefinition withStart = workflow(List.of(node("x", "agent"), node("s", "start")),
                List.of(edge("s", "x", "")));
        assertThat(bridge(withStart, new WorkflowContext()).entryNodeId()).isEqualTo("s");

        WorkflowDefinition withoutStart = workflow(List.of(node("x", "agent"), node("y", "gate")),
                List.of(edge("x", "y", "")));
        assertThat(bridge(withoutStart, new WorkflowContext()).entryNodeId()).isEqualTo("x");
    }

    private SpringGraphBridge bridge(WorkflowDefinition definition, WorkflowContext context) {
        return new SpringGraphBridge(definition, dispatcher(), context);
    }

    private static ExecutionContext context() {
        return ExecutionContext.root(RunIdentification.random(), ExecutionPipeline.builder().build());
    }

    private static WorkflowDefinition workflow(List<WorkflowDefinition.Node> nodes,
            List<WorkflowDefinition.Edge> edges) {
        return new WorkflowDefinition("wf-test", "test", "1.0.0", "draft", nodes, edges,
                List.of(), "owner");
    }

    private static WorkflowDefinition.Node node(String id, String type) {
        return new WorkflowDefinition.Node(id, type, null, null);
    }

    private static WorkflowDefinition.Edge edge(String source, String target, String condition) {
        return new WorkflowDefinition.Edge(source + "-" + target, source, target, "default", condition);
    }
}
