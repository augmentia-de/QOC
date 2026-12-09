package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.port.runtime.AgenticPattern;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PatternNodeTest {

    private static WorkflowDefinition.Node node(String type, Map<String, Object> args) {
        WorkflowDefinition.NodeData data = new WorkflowDefinition.NodeData(
                "title", "", false, "human", 0, "", List.of(), "", null, List.of(),
                "", "", null, "", "", args, null);
        return new WorkflowDefinition.Node("n1", type, new WorkflowDefinition.Point(0, 0), data);
    }

    private static WorkflowDefinition workflow(WorkflowDefinition.Node node) {
        return new WorkflowDefinition("wf", "W", "1.0.0", "draft", List.of(node),
                List.of(), List.of(), "", "");
    }

    private static DefaultNodeDispatcher dispatcher() {
        return new DefaultNodeDispatcher(null, null, null, null, Principal.anonymous(),
                null, "start", null, "", List.of());
    }

    private static AgenticPattern pattern(String name,
                                         java.util.function.Function<AgenticPattern.Request,
                                                 AgenticPattern.Result> body) {
        return new AgenticPattern() {
            @Override
            public Descriptor descriptor() {
                return new Descriptor(name, "test pattern", List.of("input"), List.of("output"));
            }

            @Override
            public Result run(Request request) {
                return body.apply(request);
            }
        };
    }

    @Test
    void patternNodeAggregatesWithoutInvokingAgents() {
        DefaultNodeDispatcher dispatcher = dispatcher();
        dispatcher.registerPattern(pattern("fixed", request -> {
            Map<String, String> outputs = new LinkedHashMap<>();
            outputs.put("a", "one");
            outputs.put("b", "two");
            return new AgenticPattern.Result("done: " + request.input(), outputs);
        }));
        WorkflowDefinition.Node node = node("pattern_voting",
                Map.of("pattern", "fixed", "agents", List.of("a", "b")));
        WorkflowContext ctx = new WorkflowContext();

        NodeResult result = dispatcher.dispatch(node, workflow(node), ctx, "hello");

        assertThat(result.status()).isEqualTo(NodeResult.Status.COMPLETED);
        assertThat(result.text()).isEqualTo("done: hello");
        assertThat(result.get("agentOutputs")).isEqualTo(Map.of("a", "one", "b", "two"));
        assertThat(ctx.getNodeOutput("n1")).isEqualTo("done: hello");
    }

    @Test
    void unknownPatternFails() {
        DefaultNodeDispatcher dispatcher = dispatcher();
        WorkflowDefinition.Node node = node("pattern_voting",
                Map.of("pattern", "missing", "agents", List.of("a")));

        NodeResult result = dispatcher.dispatch(node, workflow(node), new WorkflowContext(), "x");

        assertThat(result.status()).isEqualTo(NodeResult.Status.FAILED);
        assertThat(result.text()).contains("Unknown or unavailable agentic pattern");
    }

    @Test
    void missingAgentsFails() {
        DefaultNodeDispatcher dispatcher = dispatcher();
        dispatcher.registerPattern(pattern("fixed", request -> new AgenticPattern.Result("", Map.of())));
        WorkflowDefinition.Node node = node("pattern_voting",
                Map.of("pattern", "fixed", "agents", List.of()));

        NodeResult result = dispatcher.dispatch(node, workflow(node), new WorkflowContext(), "x");

        assertThat(result.status()).isEqualTo(NodeResult.Status.FAILED);
        assertThat(result.text()).contains("agents");
    }

    @Test
    void patternExceptionBecomesFailedNode() {
        DefaultNodeDispatcher dispatcher = dispatcher();
        dispatcher.registerPattern(pattern("broken", request -> {
            throw new IllegalStateException("aggregation failed");
        }));
        WorkflowDefinition.Node node = node("pattern_voting",
                Map.of("pattern", "broken", "agents", List.of("a")));

        NodeResult result = dispatcher.dispatch(node, workflow(node), new WorkflowContext(), "x");

        assertThat(result.status()).isEqualTo(NodeResult.Status.FAILED);
        assertThat(result.text()).contains("aggregation failed");
    }
}
