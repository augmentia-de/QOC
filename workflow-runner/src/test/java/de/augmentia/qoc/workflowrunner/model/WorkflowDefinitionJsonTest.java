package de.augmentia.qoc.workflowrunner.model;

import com.fasterxml.jackson.databind.ObjectMapper;
import de.augmentia.qoc.workflowrunner.store.WorkflowJson;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class WorkflowDefinitionJsonTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Old JSON (before introduction of systemPrompt) must still be loadable. */
    @Test
    void oldJsonWithoutSystemPromptDefaultsToEmptyString() throws Exception {
        String json = """
                {
                  "id": "wf1",
                  "name": "Old Workflow",
                  "version": "1.0.0",
                  "status": "draft",
                  "nodes": [],
                  "edges": [],
                  "agents": [],
                  "ownerId": "u1"
                }
                """;
        WorkflowDefinition def = MAPPER.readValue(json, WorkflowDefinition.class);
        assertEquals("", def.systemPrompt());
        assertEquals("u1", def.ownerId());
    }

    /** New JSON with systemPrompt is read; unknown fields are ignored. */
    @Test
    void newJsonWithSystemPromptIsRead() throws Exception {
        String json = """
                {
                  "id": "wf2",
                  "name": "New Workflow",
                  "version": "1.0.0",
                  "status": "draft",
                  "nodes": [],
                  "edges": [],
                  "agents": [],
                  "ownerId": "u1",
                  "systemPrompt": "shared prompt",
                  "someFutureField": true
                }
                """;
        WorkflowDefinition def = MAPPER.readValue(json, WorkflowDefinition.class);
        assertEquals("shared prompt", def.systemPrompt());
    }

    /** Null systemPrompt wird im Compact-Constructor zu "". */
    @Test
    void nullSystemPromptBecomesEmpty() {
        WorkflowDefinition def = new WorkflowDefinition(
                "wf3", "W", "1.0.0", "draft", List.of(), List.of(), List.of(), "u", null);
        assertEquals("", def.systemPrompt());
    }

    /** 8-arg constructor stays backwards compatible and sets "". */
    @Test
    void legacyConstructorSetsEmptySystemPrompt() {
        WorkflowDefinition def = new WorkflowDefinition(
                "wf4", "W", "1.0.0", "draft", List.of(), List.of(), List.of(), "u");
        assertEquals("", def.systemPrompt());
    }

    @Test
    void workflowJsonReadFillsMissingAndDuplicateEdgeIds() {
        String json = """
                {
                  "id": "wf-editor",
                  "name": "Editor",
                  "version": "1.0.0",
                  "status": "draft",
                  "nodes": [
                    {"id": "start", "type": "start", "data": {}},
                    {"id": "end", "type": "end", "data": {}}
                  ],
                  "edges": [
                    {"source": "start", "target": "end"},
                    {"id": "dup", "source": "start", "target": "end"},
                    {"id": "dup", "source": "start", "target": "end"},
                    {"id": "  e1  ", "source": "start", "target": "end"}
                  ],
                  "agents": [],
                  "ownerId": "u1"
                }
                """;
        WorkflowDefinition def = WorkflowJson.read(json);
        assertEquals("e-start-end-1", def.edges().get(0).id());
        assertEquals("dup", def.edges().get(1).id());
        assertEquals("dup-2", def.edges().get(2).id());
        assertEquals("e1", def.edges().get(3).id());
    }

    /** Serialisierung schreibt systemPrompt mit (Roundtrip). */
    @Test
    void roundTripKeepsSystemPrompt() throws Exception {
        WorkflowDefinition def = new WorkflowDefinition(
                "wf5", "W", "1.0.0", "draft", List.of(), List.of(), List.of(), "u", "sp");
        String json = MAPPER.writeValueAsString(def);
        assertTrue(json.contains("systemPrompt"));
        WorkflowDefinition back = MAPPER.readValue(json, WorkflowDefinition.class);
        assertEquals("sp", back.systemPrompt());
    }

    @Test
    void nodeDataRoundTripKeepsInlineAgentConfig() throws Exception {
        String json = """
                {
                  "id": "n1",
                  "type": "agent",
                  "position": {"x": 0, "y": 0},
                  "data": {
                    "title": "Roundtrip Agent",
                    "agentCategory": "example",
                    "agentName": "Roundtrip Agent",
                    "agentVersion": "1.2.3",
                    "maxTurns": 7,
                    "maxCost": 0.5,
                    "jsonOutput": true,
                    "customized": true,
                    "tools": ["read", "grep"],
                    "responseSchema": {"type": "object", "required": ["verdict"]}
                  }
                }
                """;
        WorkflowDefinition.Node node = MAPPER.readValue(json, WorkflowDefinition.Node.class);
        String saved = MAPPER.writeValueAsString(node);
        var data = MAPPER.readTree(saved).get("data");
        assertEquals("example", data.get("agentCategory").asText());
        assertEquals("1.2.3", data.get("agentVersion").asText());
        assertEquals(7, data.get("maxTurns").asInt());
        assertEquals(0.5, data.get("maxCost").asDouble());
        assertTrue(data.get("jsonOutput").asBoolean());
        assertTrue(data.get("customized").asBoolean());
        assertEquals("grep", data.get("tools").get(1).asText());
        assertEquals("verdict", data.get("responseSchema").get("required").get(0).asText());
        assertFalse(data.has("extraFields"));
    }

    @Test
    void legacyNodeDataConstructorsKeepDefaults() {
        WorkflowDefinition.NodeData canonical = new WorkflowDefinition.NodeData(
                "Agent", "a1", false, "human", 3, "", List.of(), "all", null, List.of(),
                "", "", null, "", "", Map.of(), true, null, List.of(), false, List.of());
        assertTrue(canonical.verifyOnStop().isEmpty());
        assertTrue(canonical.extraFields().isEmpty());

        WorkflowDefinition.NodeData withStrict = new WorkflowDefinition.NodeData(
                "Agent", "a1", false, "human", 3, "", List.of(), "all", null, List.of(),
                "", "", null, "", "", Map.of(), true, null, List.of(), true);
        assertTrue(withStrict.strict());
        assertTrue(withStrict.verifyOnStop().isEmpty());
        assertTrue(withStrict.extraFields().isEmpty());
    }

    @Test
    void nodeDataStaysCompatible() throws Exception {
        String json = """
                {
                  "id": "n1",
                  "type": "context_agent_executor",
                  "position": {"x": 0, "y": 0},
                  "data": {"title": "Context Agent", "agentRef": "a1"}
                }
                """;
        WorkflowDefinition.Node node = MAPPER.readValue(json, WorkflowDefinition.Node.class);
        assertEquals("context_agent_executor", node.type());
        assertEquals("a1", node.data().agentRef());
        assertEquals("Context Agent", node.data().title() == null ? "" : node.data().title());
        assertNotNull(node.data());
        assertEquals(Map.of(), node.data().args());
    }
}
