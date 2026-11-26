package de.augmentia.qoc.workflowrunner.factory.recovery;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Deterministic recovery applier.
 *
 * <p>Applies a {@code recovery_plan} (produced by {@code agent_blocker_resolver})
 * onto the workflow state: counts recoveries, mutates the increment plan
 * (layer_focus, deferred_layers) and enforces a hard cap.</p>
 */
public final class RecoveryApplier {

    public static final int DEFAULT_MAX_RECOVERIES = 2;

    public record Result(
            String status,
            String outcome,
            int recoveryCount,
            String targetNode,
            List<String> mutatedIncrements,
            List<String> deferredRequirements,
            String rationale
    ) {
        public Result {
            status = status == null ? "APPLIED" : status;
            outcome = outcome == null ? "RESCOPED" : outcome;
            mutatedIncrements = mutatedIncrements == null ? List.of() : List.copyOf(mutatedIncrements);
            deferredRequirements = deferredRequirements == null ? List.of() : List.copyOf(deferredRequirements);
            rationale = rationale == null ? "" : rationale;
            targetNode = targetNode == null ? "" : targetNode;
        }
    }

    @SuppressWarnings("unchecked")
    public Result apply(Map<String, Object> input, int maxRecoveries) {
        if (maxRecoveries <= 0) maxRecoveries = DEFAULT_MAX_RECOVERIES;

        // Read recovery plan
        Object planObj = input != null ? input.get("recovery_plan") : null;
        Map<String, Object> plan = planObj instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
        Object mutations = plan.get("mutations");
        Map<String, Object> mut = mutations instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();

        String incrementId = String.valueOf(plan.getOrDefault("increment_id", ""));
        String targetNode = String.valueOf(input != null ? input.getOrDefault("target_node", "") : "");

        // Read current recovery count from state
        int currentCount = 0;
        Object rc = input != null ? input.get("recovery_count") : null;
        if (rc instanceof Number n) currentCount = n.intValue();
        else if (rc != null) {
            try { currentCount = Integer.parseInt(String.valueOf(rc)); } catch (NumberFormatException ignored) {}
        }

        // Hard cap: if exceeded, force NEEDS_HUMAN
        if (currentCount >= maxRecoveries) {
            return new Result("APPLIED", "NEEDS_HUMAN", currentCount, targetNode,
                    List.of(), List.of(),
                    "Recovery cap reached (" + currentCount + "/" + maxRecoveries + "); escalating to human.");
        }

        int newCount = currentCount + 1;

        // Mutate increment plan
        List<String> mutated = new ArrayList<>();
        List<String> deferred = new ArrayList<>();
        Object newLayerFocus = mut.get("new_layer_focus");
        Object deferredLayers = mut.get("deferred_layers");
        if (incrementId != null && !incrementId.isBlank() && !incrementId.equals("null")) {
            mutated.add(incrementId);
        }
        if (deferredLayers instanceof List<?> dl) {
            for (Object o : dl) {
                if (o != null) deferred.add(String.valueOf(o));
            }
        }

        return new Result("APPLIED", "RESCOPED", newCount, targetNode,
                mutated, deferred,
                "Recovery #" + newCount + " applied: " + mut.getOrDefault("action", "UPDATE_SCOPE"));
    }
}
