package de.augmentia.qoc.workflowrunner.generate;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkflowPlanCompilerTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String VALID = """
            {
              "workflowName": "compiled",
              "description": "valid plan",
              "steps": [
                { "agentRole": "analyzer", "instruction": "analyze", "tools": ["read"], "dependsOn": [] },
                { "agentRole": "summarizer", "instruction": "summarize", "dependsOn": ["analyzer"] }
              ]
            }
            """;

    private final WorkflowPlanCompiler compiler = new WorkflowPlanCompiler(MAPPER);

    @Test
    void compilesAValidPlanWithStableId() {
        WorkflowPlanCompiler.BuildResult result = compiler.compile(VALID, "wf-custom", 10);

        assertTrue(result.valid(), () -> String.join("\n", result.errors()));
        assertNotNull(result.workflow());
        assertEquals("wf-custom", result.workflow().id());
        assertEquals("compiled", result.workflow().name());
        assertEquals(4, result.workflow().nodes().size());
        assertEquals(2, result.workflow().agents().size());
    }

    @Test
    void stripsMarkdownFences() {
        WorkflowPlanCompiler.BuildResult result =
                compiler.compile("```json\n" + VALID + "\n```", null, 10);

        assertTrue(result.valid(), () -> String.join("\n", result.errors()));
    }

    @Test
    void rejectsEmptyOrInvalidJson() {
        assertFalse(compiler.compile("", null, 10).valid());
        assertFalse(compiler.compile("not json", null, 10).valid());
        assertFalse(compiler.compile("{\"description\":\"missing steps\"}", null, 10).valid());
    }

    @Test
    void rejectsUnknownDependencyAndCycle() {
        String unknownDependency = """
                { "workflowName": "bad", "steps": [
                  { "agentRole": "a", "instruction": "x", "dependsOn": ["missing"] }
                ] }
                """;
        assertFalse(compiler.compile(unknownDependency, null, 10).valid());

        String cycle = """
                { "workflowName": "cycle", "steps": [
                  { "agentRole": "a", "instruction": "x", "dependsOn": ["b"] },
                  { "agentRole": "b", "instruction": "y", "dependsOn": ["a"] }
                ] }
                """;
        assertFalse(compiler.compile(cycle, null, 10).valid());
    }

    @Test
    void enforcesMaxSteps() {
        WorkflowPlanCompiler.BuildResult result = compiler.compile(VALID, null, 1);

        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("max steps")),
                () -> String.join("\n", result.errors()));
    }

    @Test
    void returnsContractWarningsSeparatelyFromErrors() {
        WorkflowPlanCompiler.BuildResult result = compiler.compile(VALID, null, 10);

        assertTrue(result.valid(), () -> String.join("\n", result.errors()));
        assertFalse(result.warnings().isEmpty(),
                "generated nodes have no outputContract, so warnings are expected");
    }
}
