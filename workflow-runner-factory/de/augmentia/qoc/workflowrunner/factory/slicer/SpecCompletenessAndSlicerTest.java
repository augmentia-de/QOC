package de.augmentia.qoc.workflowrunner.factory.slicer;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SpecCompletenessAndSlicerTest {

    private final SpecCompletenessAndSlicer slicer = new SpecCompletenessAndSlicer();

    @Test
    void completeSpecProducesIncrements() {
        Map<String, Object> input = Map.of("service_spec_ref", "docs/spec.md");
        var result = slicer.slice(input);
        assertEquals("SPEC_COMPLETE", result.outcome());
        assertFalse(result.incrementPlan().isEmpty());
        assertEquals(5, result.incrementPlan().size());
    }

    @Test
    void missingSpecRef() {
        Map<String, Object> input = Map.of();
        var result = slicer.slice(input);
        assertEquals("SPEC_INCOMPLETE", result.outcome());
        assertTrue(result.missingSpecItems().contains("service_spec_ref"));
    }

    @Test
    void nullInput() {
        var result = slicer.slice(null);
        assertEquals("SPEC_INCOMPLETE", result.outcome());
    }

    @Test
    void incrementsHaveDependsOn() {
        Map<String, Object> input = Map.of("service_spec_ref", "docs/spec.md");
        var result = slicer.slice(input);
        var first = result.incrementPlan().get(0);
        assertEquals("INC-01", first.get("increment_id"));
        assertEquals(List.of(), first.get("depends_on"));
        var second = result.incrementPlan().get(1);
        assertEquals(List.of("INC-01"), second.get("depends_on"));
    }

    @Test
    void incrementsHaveTargetPackages() {
        Map<String, Object> input = Map.of("service_spec_ref", "docs/spec.md");
        var result = slicer.slice(input);
        for (var inc : result.incrementPlan()) {
            assertNotNull(inc.get("target_packages"));
            assertFalse(((List<?>) inc.get("target_packages")).isEmpty());
        }
    }
}
