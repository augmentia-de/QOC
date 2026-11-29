package de.augmentia.qoc.workflowrunner.factory.incrementdispatcher;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class IncrementDispatcherTest {

    private final IncrementDispatcher dispatcher = new IncrementDispatcher();

    @Test
    void dispatchesFirstPlanned() {
        Map<String, Object> input = Map.of(
            "increment_plan", List.of(
                Map.of("increment_id", "INC-01", "increment_status", "PLANNED", "depends_on", List.of()),
                Map.of("increment_id", "INC-02", "increment_status", "PLANNED", "depends_on", List.of("INC-01"))
            ),
            "completed_increments", List.of()
        );
        var result = dispatcher.dispatch(input);
        assertEquals("DISPATCHED", result.status());
        assertEquals("INC-01", result.activeIncrementId());
    }

    @Test
    void respectsDependencies() {
        Map<String, Object> input = Map.of(
            "increment_plan", List.of(
                Map.of("increment_id", "INC-01", "increment_status", "COMPLETED", "depends_on", List.of()),
                Map.of("increment_id", "INC-02", "increment_status", "PLANNED", "depends_on", List.of("INC-01"))
            ),
            "completed_increments", List.of("INC-01")
        );
        var result = dispatcher.dispatch(input);
        assertEquals("DISPATCHED", result.status());
        assertEquals("INC-02", result.activeIncrementId());
    }

    @Test
    void noDispatchableIncrements() {
        Map<String, Object> input = Map.of(
            "increment_plan", List.of(
                Map.of("increment_id", "INC-01", "increment_status", "COMPLETED", "depends_on", List.of())
            ),
            "completed_increments", List.of("INC-01")
        );
        var result = dispatcher.dispatch(input);
        assertEquals("ALL_COMPLETED", result.status());
        assertTrue(result.activeIncrementId().isEmpty());
    }

    @Test
    void nullInput() {
        var result = dispatcher.dispatch(null);
        assertEquals("DISPATCHED", result.status());
    }
}
