package de.augmentia.qoc.workflowrunner.factory.incrementdispatcher;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class IncrementDispatcherTest {

    private static List<Map<String, Object>> plan() {
        return List.of(
                Map.of("increment_id", "INC-01", "increment_status", "PLANNED", "depends_on", List.of()),
                Map.of("increment_id", "INC-02", "increment_status", "PLANNED", "depends_on", List.of("INC-01")),
                Map.of("increment_id", "INC-03", "increment_status", "PLANNED", "depends_on", List.of("INC-02")));
    }

    @Test
    void skipsCompletedIncrementAndAdvancesToTheNextOne() {
        IncrementDispatcher.Result result = new IncrementDispatcher().dispatch(Map.of(
                "increment_plan", plan(),
                "completed_increments", List.of("INC-01")));
        assertEquals("DISPATCHED", result.status());
        assertEquals("INC-02", result.activeIncrementId());
    }

    @Test
    void reportsAllCompletedWhenEveryIncrementIsCompleted() {
        IncrementDispatcher.Result result = new IncrementDispatcher().dispatch(Map.of(
                "increment_plan", plan(),
                "completed_increments", List.of("INC-01", "INC-02", "INC-03")));
        assertEquals("ALL_COMPLETED", result.status());
    }

    @Test
    void keepsDependencyOrderForTheFirstIncrement() {
        IncrementDispatcher.Result result = new IncrementDispatcher().dispatch(Map.of(
                "increment_plan", plan(),
                "completed_increments", List.of()));
        assertEquals("INC-01", result.activeIncrementId());
    }
}
