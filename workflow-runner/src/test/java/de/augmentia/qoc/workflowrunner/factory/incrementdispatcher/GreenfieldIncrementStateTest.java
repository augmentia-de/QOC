package de.augmentia.qoc.workflowrunner.factory.incrementdispatcher;

import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GreenfieldIncrementStateTest {

    private static Map<String, Object> plan(String... ids) {
        List<Map<String, Object>> incs = new java.util.ArrayList<>();
        for (String id : ids) {
            incs.add(Map.of("increment_id", id, "increment_status", "PLANNED", "depends_on", List.of()));
        }
        return Map.of("increment_plan", incs);
    }

    @Test
    void dispatchesFirstPlanned() {
        var r = new IncrementDispatcher().dispatch(plan("INC-01", "INC-02"));
        assertEquals("DISPATCHED", r.status());
        assertEquals("INC-01", r.activeIncrementId());
    }

    @Test
    void respectsDependsOn() {
        Map<String, Object> input = Map.of(
                "increment_plan", List.of(
                        Map.of("increment_id", "INC-01", "increment_status", "PLANNED", "depends_on", List.of()),
                        Map.of("increment_id", "INC-02", "increment_status", "PLANNED", "depends_on", List.of("INC-01"))
                ),
                "completed_increments", List.of()
        );
        var r = new IncrementDispatcher().dispatch(input);
        assertEquals("INC-01", r.activeIncrementId());
    }

    @Test
    void dispatchesDependentAfterCompletion() {
        Map<String, Object> input = Map.of(
                "increment_plan", List.of(
                        Map.of("increment_id", "INC-01", "increment_status", "COMPLETED", "depends_on", List.of()),
                        Map.of("increment_id", "INC-02", "increment_status", "PLANNED", "depends_on", List.of("INC-01"))
                ),
                "completed_increments", List.of("INC-01")
        );
        var r = new IncrementDispatcher().dispatch(input);
        assertEquals("DISPATCHED", r.status());
        assertEquals("INC-02", r.activeIncrementId());
    }

    @Test
    void allCompletedWhenNoDispatchable() {
        Map<String, Object> input = Map.of(
                "increment_plan", List.of(
                        Map.of("increment_id", "INC-01", "increment_status", "COMPLETED", "depends_on", List.of())
                ),
                "completed_increments", List.of("INC-01")
        );
        var r = new IncrementDispatcher().dispatch(input);
        assertEquals("ALL_COMPLETED", r.status());
        assertTrue(r.activeIncrementId().isEmpty());
    }

    @Test
    void nullInputReturnsDispatched() {
        var r = new IncrementDispatcher().dispatch(null);
        assertEquals("DISPATCHED", r.status());
    }

    @Test
    void stateKeyAllIncrementsCompleted() {
        // Verify the dispatcher result drives the state key
        WorkflowContext ctx = new WorkflowContext();
        ctx.setState("all_increments_completed", false);
        Map<String, Object> input = Map.of(
                "increment_plan", List.of(
                        Map.of("increment_id", "INC-01", "increment_status", "COMPLETED", "depends_on", List.of())
                ),
                "completed_increments", List.of("INC-01")
        );
        var r = new IncrementDispatcher().dispatch(input);
        ctx.setState("all_increments_completed", "ALL_COMPLETED".equals(r.status()));
        assertEquals(true, ctx.getState("all_increments_completed"));
    }
}
