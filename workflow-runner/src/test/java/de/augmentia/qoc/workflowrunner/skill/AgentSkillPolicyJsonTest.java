package de.augmentia.qoc.workflowrunner.skill;

import de.augmentia.oc.engine.runtime.skill.AgentSkillPolicy;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.store.WorkflowJson;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentSkillPolicyJsonTest {

    @Test
    void legacyArrayIsReadAsFixedPolicy() throws Exception {
        WorkflowDefinition.Agent agent = read("""
                {
                  "id": "a",
                  "name": "A",
                  "skills": ["skill-loading-proof"]
                }
                """);

        assertNotNull(agent.skills());
        assertEquals(AgentSkillPolicy.Mode.FIXED, agent.skills().mode());
        assertTrue(agent.skills().fixed().contains("skill-loading-proof"));
    }

    @Test
    void objectFormIsReadWithTopKAndFixedSkills() throws Exception {
        WorkflowDefinition.Agent agent = read("""
                {
                  "id": "a",
                  "name": "A",
                  "skills": {
                    "mode": "top-k",
                    "fixed": ["skill-loading-proof"],
                    "allow": ["skill-*"],
                    "max": 4,
                    "filter": {
                      "topK": 2,
                      "minScore": 0.1,
                      "thresholdCount": 0
                    }
                  }
                }
                """);

        assertNotNull(agent.skills());
        assertEquals(AgentSkillPolicy.Mode.TOP_K, agent.skills().mode());
        assertEquals(java.util.List.of("skill-loading-proof"), agent.skills().fixed());
        assertEquals(2, agent.skills().filter().topK());
        assertEquals(0, agent.skills().filter().thresholdCount());
    }

    @Test
    void objectFormRoundTripsAsObject() throws Exception {
        WorkflowDefinition.Agent agent = new WorkflowDefinition.Agent(
                "a", "A", "1.0.0", "", "", 0.2, 100, 1.0,
                java.util.List.of(), java.util.List.of(), java.util.List.of(), java.util.List.of(),
                false, true, "", null, "", java.util.List.of("*"), "all",
                AgentSkillPolicy.topK(java.util.List.of("fixed"), null, 3),
                10, 1.0, false, java.util.List.of(), "");

        String json = WorkflowJson.mapper().writeValueAsString(agent);

        assertTrue(json.contains("\"skills\""));
        assertTrue(json.contains("\"mode\":\"TOP_K\""));
        assertTrue(json.contains("\"fixed\":[\"fixed\"]"));
    }

    private static WorkflowDefinition.Agent read(String json) throws Exception {
        return WorkflowJson.mapper().readValue(json, WorkflowDefinition.Agent.class);
    }
}
