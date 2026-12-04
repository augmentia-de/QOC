package de.augmentia.qoc.workflowrunner.store;

import de.augmentia.oc.engine.runtime.skill.AgentSkillPolicy;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class WorkflowJsonHashTest {

    @Test
    void agentConfigHashIsStableAndSensitiveToAgentChanges() {
        WorkflowDefinition first = definition("agent-a", "prompt A");
        WorkflowDefinition same = definition("agent-a", "prompt A");
        WorkflowDefinition changed = definition("agent-a", "prompt B");

        assertEquals(WorkflowJson.agentConfigHash(first), WorkflowJson.agentConfigHash(same));
        assertNotEquals(WorkflowJson.agentConfigHash(first), WorkflowJson.agentConfigHash(changed));
    }

    private static WorkflowDefinition definition(String id, String prompt) {
        WorkflowDefinition.Agent agent = new WorkflowDefinition.Agent(
                id, id, "1.0.0", "test", "model", 0.1, 1024, 1.0,
                List.of(), List.of(), List.of(), List.of(), false, true, prompt,
                null, "", List.of(), "all", AgentSkillPolicy.none(), 10, 1.0, false, List.of(), "");
        return new WorkflowDefinition("wf-" + id, "workflow", "1.0.0", "draft",
                List.of(), List.of(), List.of(agent), "");
    }
}
