package de.augmentia.qoc.workflowrunner.factory.incrementdispatcher;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Deterministic increment dispatcher.
 * Selects the next PLANNED increment based on depends_on resolution.
 */
public final class IncrementDispatcher {

    public record Result(
            String status,
            String activeIncrementId,
            String outcome,
            String rationale
    ) {
        public Result {
            status = status == null ? "DISPATCHED" : status;
            activeIncrementId = activeIncrementId == null ? "" : activeIncrementId;
            outcome = outcome == null ? "DISPATCHED" : outcome;
            rationale = rationale == null ? "" : rationale;
        }
    }

    @SuppressWarnings("unchecked")
    public Result dispatch(Map<String, Object> input) {
        List<Map<String, Object>> increments = new ArrayList<>();
        Object plan = input != null ? input.get("increment_plan") : null;
        if (plan instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Map<?, ?> m) {
                    increments.add((Map<String, Object>) m);
                }
            }
        }

        // Find completed increment IDs
        List<String> completed = new ArrayList<>();
        Object completedObj = input != null ? input.get("completed_increments") : null;
        if (completedObj instanceof List<?> cl) {
            for (Object o : cl) {
                completed.add(String.valueOf(o));
            }
        }

        // Find next dispatchable increment (PLANNED + not already completed +
        // all depends_on completed). Skipping completed increments is what
        // advances INC-01 -> INC-02; without it the first dependency-free
        // increment was selected forever.
        for (Map<String, Object> inc : increments) {
            String status = String.valueOf(inc.getOrDefault("increment_status", "PLANNED"));
            if (!"PLANNED".equals(status)) continue;
            String incrementId = String.valueOf(inc.getOrDefault("increment_id", ""));
            if (!incrementId.isBlank() && completed.contains(incrementId)) continue;

            List<String> deps = new ArrayList<>();
            Object depsObj = inc.get("depends_on");
            if (depsObj instanceof List<?> dl) {
                for (Object o : dl) deps.add(String.valueOf(o));
            }

            boolean allDepsCompleted = true;
            for (String dep : deps) {
                if (!completed.contains(dep)) {
                    allDepsCompleted = false;
                    break;
                }
            }

            if (allDepsCompleted) {
                String id = String.valueOf(inc.get("increment_id"));
                return new Result("DISPATCHED", id, "DISPATCHED",
                        "Dispatched increment " + id + " (all dependencies satisfied)");
            }
        }

        if (!increments.isEmpty()) {
            return new Result("ALL_COMPLETED", "", "ALL_COMPLETED",
                    "No dispatchable increments remaining (all completed or blocked)");
        }
        return new Result("DISPATCHED", "", "DISPATCHED",
                "No increment plan available");
    }
}
