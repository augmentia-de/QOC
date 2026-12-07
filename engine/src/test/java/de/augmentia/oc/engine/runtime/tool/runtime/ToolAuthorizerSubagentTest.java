package de.augmentia.oc.engine.runtime.tool.runtime;

import de.augmentia.oc.engine.core.contract.permission.PermissionRequest;
import de.augmentia.oc.engine.core.contract.tool.ToolCall;
import de.augmentia.oc.engine.core.contract.tool.ToolContext;
import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.json.Schema;
import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.CallId;
import de.augmentia.oc.engine.core.model.MessageId;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.model.ToolName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ToolAuthorizerSubagentTest {

    private static final ToolDefinition SUBAGENT = new ToolDefinition(
            new ToolName("subagent"), "", Schema.obj(Map.of()), Option.none(),
            (input, context) -> null, null);

    private static ToolContext context() {
        return new ToolContext(SessionId.create(), AgentId.create(), MessageId.create(), CallId.create());
    }

    @Test
    void singleSubagentUsesAgentNameAsPermissionResource() {
        ToolCall call = new ToolCall(CallId.create(), new ToolName("subagent"),
                JsonValue.of(Map.of(
                        "agent", JsonValue.of("egm-zoom-out"),
                        "prompt", JsonValue.of("review"))));

        PermissionRequest request = ToolAuthorizer.defaultAuthorizer().request(context(), SUBAGENT, call);

        assertEquals("subagent", request.action());
        assertEquals(List.of("egm-zoom-out"), request.resources());
    }

    @Test
    void parallelSubagentBatchUsesEveryAgentName() {
        JsonValue tasks = JsonValue.of(List.of(
                JsonValue.of(Map.of("agent", JsonValue.of("egm-zoom-out"))),
                JsonValue.of(Map.of("agent", JsonValue.of("egm-design")))));
        ToolCall call = new ToolCall(CallId.create(), new ToolName("subagent"),
                JsonValue.of(Map.of("parallel", JsonValue.of(true), "tasks", tasks)));

        PermissionRequest request = ToolAuthorizer.defaultAuthorizer().request(context(), SUBAGENT, call);

        assertEquals(List.of("egm-zoom-out", "egm-design"), request.resources());
    }
}
