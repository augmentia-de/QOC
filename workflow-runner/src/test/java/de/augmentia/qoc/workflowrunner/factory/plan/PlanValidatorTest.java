package de.augmentia.qoc.workflowrunner.factory.plan;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlanValidatorTest {

    private static Map<String, Object> increment(String id, int sequence, List<String> dependsOn) {
        Map<String, Object> inc = new LinkedHashMap<>();
        inc.put("increment_id", id);
        inc.put("sequence", sequence);
        inc.put("title", "Increment " + id);
        inc.put("layer_focus", List.of("DOMAIN"));
        inc.put("use_case_ids", List.of("UC-01"));
        inc.put("depends_on", dependsOn);
        inc.put("target_packages", List.of("com.example.demo.domain"));
        inc.put("increment_status", "PLANNED");
        inc.put("retry_count", 0);
        return inc;
    }

    private static Map<String, Object> input(List<Map<String, Object>> plan) {
        return Map.of("increment_plan", plan);
    }

    @Test
    void acceptsAValidAcyclicPlan() {
        PlanValidator.Result result = new PlanValidator().validate(input(List.of(
                increment("INC-01", 1, List.of()),
                increment("INC-02", 2, List.of("INC-01")))));

        assertTrue(result.valid(), () -> result.errors().toString());
        assertTrue(result.errors().isEmpty());
        assertTrue(result.incrementPlan().size() == 2);
    }

    @Test
    void rejectsDuplicateIncrementIds() {
        PlanValidator.Result result = new PlanValidator().validate(input(List.of(
                increment("INC-01", 1, List.of()),
                increment("INC-01", 2, List.of()))));

        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("duplicate increment_id")));
    }

    @Test
    void rejectsDependencyCycle() {
        PlanValidator.Result result = new PlanValidator().validate(input(List.of(
                increment("INC-01", 1, List.of("INC-02")),
                increment("INC-02", 2, List.of("INC-01")))));

        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("dependency cycle")));
    }

    @Test
    void rejectsUnknownDependency() {
        PlanValidator.Result result = new PlanValidator().validate(input(List.of(
                increment("INC-01", 1, List.of("INC-99")))));

        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("unknown increment")));
    }

    @Test
    void rejectsSelfDependency() {
        PlanValidator.Result result = new PlanValidator().validate(input(List.of(
                increment("INC-01", 1, List.of("INC-01")))));

        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("must not contain the increment itself")));
    }

    @Test
    void rejectsSequenceGap() {
        PlanValidator.Result result = new PlanValidator().validate(input(List.of(
                increment("INC-01", 1, List.of()),
                increment("INC-03", 3, List.of()))));

        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("contiguous")));
    }

    @Test
    void rejectsDuplicateSequence() {
        PlanValidator.Result result = new PlanValidator().validate(input(List.of(
                increment("INC-01", 1, List.of()),
                increment("INC-02", 1, List.of()))));

        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("duplicate sequence")));
    }

    @Test
    void rejectsTooManyIncrements() {
        List<Map<String, Object>> plan = new ArrayList<>();
        for (int i = 1; i <= PlanValidator.MAX_INCREMENTS + 1; i++) {
            plan.add(increment(String.format("INC-%02d", i), i, List.of()));
        }
        PlanValidator.Result result = new PlanValidator().validate(input(plan));

        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("between 1 and 12")));
    }

    @Test
    void rejectsInvalidTargetPackage() {
        Map<String, Object> inc = increment("INC-01", 1, List.of());
        inc.put("target_packages", List.of("not a package"));
        PlanValidator.Result result = new PlanValidator().validate(input(List.of(inc)));

        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("invalid package")));
    }

    @Test
    void rejectsMissingPlan() {
        PlanValidator.Result result = new PlanValidator().validate(Map.of());

        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("increment_plan is required")));
    }
}
