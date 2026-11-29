package de.augmentia.qoc.workflowrunner.factory.recovery;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RecoveryApplierTest {

    @Test
    void rescopesWhenUnderCap() {
        Map<String, Object> input = Map.of(
                "recovery_plan", Map.of(
                        "increment_id", "INC-01",
                        "mutations", Map.of(
                                "action", "UPDATE_INCREMENT_SCOPE",
                                "new_layer_focus", List.of("DOMAIN"),
                                "deferred_layers", List.of("PERSISTENCE")
                        )
                ),
                "target_node", "n_increment_dispatcher",
                "recovery_count", 0
        );
        RecoveryApplier.Result r = new RecoveryApplier().apply(input, 2);
        assertEquals("APPLIED", r.status());
        assertEquals("RESCOPED", r.outcome());
        assertEquals(1, r.recoveryCount());
        assertEquals(List.of("INC-01"), r.mutatedIncrements());
        assertEquals(List.of("PERSISTENCE"), r.deferredRequirements());
    }

    @Test
    void escalatesWhenCapReached() {
        Map<String, Object> input = Map.of(
                "recovery_plan", Map.of("increment_id", "INC-01", "mutations", Map.of()),
                "target_node", "n_increment_dispatcher",
                "recovery_count", 2
        );
        RecoveryApplier.Result r = new RecoveryApplier().apply(input, 2);
        assertEquals("NEEDS_HUMAN", r.outcome());
        assertEquals(2, r.recoveryCount());
        assertTrue(r.rationale().contains("cap reached"));
    }

    @Test
    void defaultMaxRecoveries() {
        Map<String, Object> input = Map.of(
                "recovery_plan", Map.of("increment_id", "INC-02", "mutations", Map.of()),
                "recovery_count", 0
        );
        RecoveryApplier.Result r = new RecoveryApplier().apply(input, 0);
        assertEquals("RESCOPED", r.outcome());
        assertEquals(1, r.recoveryCount());
    }

    @Test
    void nullInputDoesNotCrash() {
        RecoveryApplier.Result r = new RecoveryApplier().apply(null, 2);
        assertEquals("APPLIED", r.status());
        assertEquals("RESCOPED", r.outcome());
    }
}
