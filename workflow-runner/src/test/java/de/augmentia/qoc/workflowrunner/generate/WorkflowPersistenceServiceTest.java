package de.augmentia.qoc.workflowrunner.generate;

import com.fasterxml.jackson.databind.ObjectMapper;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.store.AgentStorePort;
import de.augmentia.qoc.workflowrunner.store.InMemoryWorkflowStore;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkflowPersistenceServiceTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String PLAN = """
            {
              "workflowName": "persist-test",
              "description": "persists agents",
              "steps": [
                { "agentRole": "analyzer", "instruction": "analyze", "tools": ["read"], "dependsOn": [] },
                { "agentRole": "summarizer", "instruction": "summarize", "dependsOn": ["analyzer"] }
              ]
            }
            """;

    @Test
    void persistsAgentsAndRewritesNodeRefs() {
        InMemoryWorkflowStore store = new InMemoryWorkflowStore();
        MemoryAgentStore agents = new MemoryAgentStore();
        WorkflowDefinition generated = new WorkflowPlanCompiler(MAPPER)
                .compile(PLAN, "wf-persist", 10).workflow();
        assertNotNull(generated);

        WorkflowDefinition saved = new WorkflowPersistenceService(store, agents).persist(generated);

        assertEquals("wf-persist", saved.id());
        assertEquals(2, saved.agents().size());
        assertTrue(saved.agents().stream().allMatch(a -> a.id().startsWith("gen-wf-persist-")));
        assertTrue(saved.nodes().stream()
                        .filter(n -> "agent".equals(n.type()))
                        .allMatch(n -> n.data().agentRef().startsWith("gen-wf-persist-")),
                "node agent refs must point to persisted agents");
        assertEquals(2, agents.list().size());
        assertNotNull(store.get("wf-persist"));
        assertEquals(saved.id(), store.get("wf-persist").id());
    }

    @Test
    void withoutAgentStoreTheWorkflowKeepsInlineAgents() {
        InMemoryWorkflowStore store = new InMemoryWorkflowStore();
        WorkflowDefinition generated = new WorkflowPlanCompiler(MAPPER)
                .compile(PLAN, "wf-inline", 10).workflow();
        assertNotNull(generated);

        WorkflowDefinition saved = new WorkflowPersistenceService(store, null).persist(generated);

        assertEquals(List.of("analyzer", "summarizer"),
                saved.agents().stream().map(WorkflowDefinition.Agent::id).toList());
        assertTrue(saved.nodes().stream()
                        .filter(n -> "agent".equals(n.type()))
                        .allMatch(n -> "analyzer".equals(n.data().agentRef())
                                || "summarizer".equals(n.data().agentRef())),
                "inline agent refs must remain unchanged");
        assertNotNull(store.get("wf-inline"));
    }

    private static final class MemoryAgentStore implements AgentStorePort {
        private final Map<String, WorkflowDefinition.Agent> agents = new LinkedHashMap<>();

        @Override
        public WorkflowDefinition.Agent get(String id) {
            return agents.get(id);
        }

        @Override
        public boolean delete(String id) {
            return agents.remove(id) != null;
        }

        @Override
        public List<String> list() {
            return new ArrayList<>(agents.keySet());
        }

        @Override
        public List<WorkflowDefinition.Agent> listAll() {
            return new ArrayList<>(agents.values());
        }

        @Override
        public List<WorkflowDefinition.Agent> listAll(String userId, boolean isAdmin) {
            return listAll();
        }

        @Override
        public WorkflowDefinition.Agent save(String id, WorkflowDefinition.Agent agent) {
            agents.put(id, agent);
            return agent;
        }

        @Override
        public WorkflowDefinition.Agent create(String name) {
            WorkflowDefinition.Agent agent = new WorkflowDefinition.Agent(
                    name, name, "1.0.0", "", "", 0.3, 4096, 1.0,
                    List.of(), List.of(), List.of(), List.of(), false, true, "",
                    null, "", List.of("*"), "all", List.of(), 10, 1.0, false, List.of(), "");
            return save(name, agent);
        }
    }
}
