package de.augmentia.qoc.workflowrunner.runner;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SubworkflowResultPropagationTest {

    @Test
    void mergesJsonResultIntoStructured() {
        Map<String, Object> structured = new LinkedHashMap<>();
        structured.put("subworkflow", "sub_verification_cascade");
        DefaultNodeDispatcher.mergeSubworkflowResult(structured,
                "{\"gate_status\":\"PASS\",\"failed_stage\":\"\",\"diagnostics\":[]}");
        assertEquals("PASS", structured.get("gate_status"));
        assertEquals("sub_verification_cascade", structured.get("subworkflow"));
    }

    @Test
    void mergesMapResultIntoStructured() {
        Map<String, Object> structured = new LinkedHashMap<>();
        Map<String, Object> result = Map.of("gate_status", "FAIL_HARD", "failed_stage", "COMPILE");
        DefaultNodeDispatcher.mergeSubworkflowResult(structured, result);
        assertEquals("FAIL_HARD", structured.get("gate_status"));
        assertEquals("COMPILE", structured.get("failed_stage"));
    }

    @Test
    void nonJsonResultStoredAsResult() {
        Map<String, Object> structured = new LinkedHashMap<>();
        DefaultNodeDispatcher.mergeSubworkflowResult(structured, "done");
        assertEquals("done", structured.get("result"));
    }

    @Test
    void nullResultIsNoop() {
        Map<String, Object> structured = new LinkedHashMap<>();
        structured.put("x", 1);
        DefaultNodeDispatcher.mergeSubworkflowResult(structured, null);
        assertEquals(1, structured.get("x"));
        assertFalse(structured.containsKey("result"));
    }

    @Test
    void nullStructuredIsNoop() {
        assertDoesNotThrow(() -> DefaultNodeDispatcher.mergeSubworkflowResult(null, "done"));
    }
}
