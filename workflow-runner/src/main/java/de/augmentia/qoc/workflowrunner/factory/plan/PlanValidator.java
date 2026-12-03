package de.augmentia.qoc.workflowrunner.factory.plan;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Deterministic semantic validation of an increment plan.
 *
 * <p>The JSON schema of an agent can enforce the shape of a plan (required
 * fields, enums, array bounds). This validator covers the invariants a JSON
 * schema cannot express: unique increment IDs, a contiguous sequence, resolved
 * dependencies and an acyclic dependency graph.</p>
 *
 * <p>It deliberately does not inspect the workspace. Impact-specific checks
 * (files exist, symbols resolve) belong to the brownfield change-surface
 * validator.</p>
 */
public final class PlanValidator {

    public static final int MIN_INCREMENTS = 1;
    public static final int MAX_INCREMENTS = 12;

    private static final Pattern INCREMENT_ID = Pattern.compile("^[A-Z][A-Z0-9_-]{1,31}$");
    private static final Pattern PACKAGE_NAME =
            Pattern.compile("^[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)*$");

    private static final Set<String> STATUSES = Set.of(
            "PLANNED", "IN_PROGRESS", "IMPLEMENTED", "COMPLETED", "BLOCKED", "REWORK_REQUIRED");

    /** Result of one plan validation. */
    public record Result(
            boolean valid,
            List<String> errors,
            List<String> warnings,
            List<Map<String, Object>> incrementPlan
    ) {
        public Result {
            errors = errors == null ? List.of() : List.copyOf(errors);
            warnings = warnings == null ? List.of() : List.copyOf(warnings);
            incrementPlan = incrementPlan == null ? List.of() : List.copyOf(incrementPlan);
        }
    }

    public Result validate(Map<String, Object> input) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        List<Map<String, Object>> plan = extractPlan(input);
        if (plan == null) {
            errors.add("increment_plan is required and must be an array");
            return new Result(false, errors, warnings, List.of());
        }
        if (plan.size() < MIN_INCREMENTS || plan.size() > MAX_INCREMENTS) {
            errors.add("increment_plan must contain between " + MIN_INCREMENTS
                    + " and " + MAX_INCREMENTS + " increments (found " + plan.size() + ")");
        }

        Map<String, Map<String, Object>> byId = new LinkedHashMap<>();
        Set<Integer> sequences = new LinkedHashSet<>();
        List<String> order = new ArrayList<>();

        for (int i = 0; i < plan.size(); i++) {
            Map<String, Object> inc = plan.get(i);
            String where = "increment_plan[" + i + "]";
            if (inc == null) {
                errors.add(where + " must be an object");
                continue;
            }

            String id = text(inc.get("increment_id"));
            if (id.isBlank()) {
                errors.add(where + ".increment_id is required");
            } else if (!INCREMENT_ID.matcher(id).matches()) {
                errors.add(where + ".increment_id has invalid format: " + id);
            } else if (byId.containsKey(id)) {
                errors.add("duplicate increment_id: " + id);
            } else {
                byId.put(id, inc);
                order.add(id);
            }

            Integer sequence = integer(inc.get("sequence"));
            if (sequence == null || sequence < 1) {
                errors.add(where + ".sequence must be an integer >= 1");
            } else if (!sequences.add(sequence)) {
                errors.add("duplicate sequence: " + sequence);
            }

            if (text(inc.get("title")).isBlank()) {
                errors.add(where + ".title is required");
            }

            if (strings(inc.get("layer_focus")).isEmpty()) {
                errors.add(where + ".layer_focus must contain at least one entry");
            }

            if (strings(inc.get("use_case_ids")).isEmpty()) {
                errors.add(where + ".use_case_ids must contain at least one entry");
            }

            List<String> packages = strings(inc.get("target_packages"));
            if (packages.isEmpty()) {
                errors.add(where + ".target_packages must contain at least one package");
            } else {
                for (String pkg : packages) {
                    if (!PACKAGE_NAME.matcher(pkg).matches()) {
                        errors.add(where + ".target_packages contains an invalid package: " + pkg);
                    }
                }
            }

            String status = text(inc.get("increment_status"));
            if (status.isBlank()) {
                errors.add(where + ".increment_status is required");
            } else if (!STATUSES.contains(status.toUpperCase(Locale.ROOT))) {
                errors.add(where + ".increment_status is invalid: " + status);
            }

            Integer retry = integer(inc.get("retry_count"));
            if (retry == null || retry < 0) {
                errors.add(where + ".retry_count must be an integer >= 0");
            }

            List<String> deps = strings(inc.get("depends_on"));
            if (!id.isBlank() && deps.contains(id)) {
                errors.add(where + ".depends_on must not contain the increment itself: " + id);
            }
        }

        // The sequence must be exactly 1..N, not merely unique.
        for (int expected = 1; expected <= plan.size(); expected++) {
            if (!sequences.contains(expected)) {
                errors.add("increment sequence must be contiguous 1.." + plan.size()
                        + "; missing " + expected);
                break;
            }
        }

        // Dependencies must resolve.
        for (String id : order) {
            Map<String, Object> inc = byId.get(id);
            for (String dep : strings(inc.get("depends_on"))) {
                if (!byId.containsKey(dep)) {
                    errors.add("increment '" + id + "' depends_on unknown increment '" + dep + "'");
                }
            }
        }

        // Dependencies must be acyclic.
        List<String> cycle = findCycle(byId);
        if (!cycle.isEmpty()) {
            errors.add("increment dependency cycle: " + String.join(" -> ", cycle));
        }

        return new Result(errors.isEmpty(), errors, warnings, plan);
    }

    private static List<String> findCycle(Map<String, Map<String, Object>> byId) {
        Map<String, Integer> state = new LinkedHashMap<>();
        List<String> path = new ArrayList<>();
        for (String id : byId.keySet()) {
            List<String> cycle = visit(id, byId, state, path);
            if (!cycle.isEmpty()) return cycle;
        }
        return List.of();
    }

    private static List<String> visit(String id, Map<String, Map<String, Object>> byId,
                                      Map<String, Integer> state, List<String> path) {
        Integer current = state.getOrDefault(id, 0);
        if (current == 1) {
            int start = path.indexOf(id);
            List<String> cycle = new ArrayList<>(path.subList(start < 0 ? 0 : start, path.size()));
            cycle.add(id);
            return cycle;
        }
        if (current == 2) return List.of();

        state.put(id, 1);
        path.add(id);
        Map<String, Object> inc = byId.get(id);
        if (inc != null) {
            for (String dep : strings(inc.get("depends_on"))) {
                if (!byId.containsKey(dep)) continue;
                List<String> cycle = visit(dep, byId, state, path);
                if (!cycle.isEmpty()) return cycle;
            }
        }
        path.remove(path.size() - 1);
        state.put(id, 2);
        return List.of();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> extractPlan(Map<String, Object> input) {
        if (input == null) return null;
        Object plan = input.get("increment_plan");
        if (plan == null) plan = input.get("incrementPlan");
        if (plan == null && input.get("data") instanceof Map<?, ?> data) {
            return extractPlan((Map<String, Object>) data);
        }
        if (plan == null && input.get("nodeOutput") instanceof Map<?, ?> nodeOutput) {
            return extractPlan((Map<String, Object>) nodeOutput);
        }
        if (plan instanceof List<?> list) {
            List<Map<String, Object>> out = new ArrayList<>();
            for (Object item : list) {
                if (!(item instanceof Map<?, ?> map)) return null;
                out.add((Map<String, Object>) map);
            }
            return out;
        }
        return null;
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static Integer integer(Object value) {
        if (value instanceof Number number) return number.intValue();
        if (value instanceof String string) {
            try {
                return Integer.parseInt(string.trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private static List<String> strings(Object value) {
        if (value == null) return List.of();
        if (value instanceof Collection<?> collection) {
            List<String> out = new ArrayList<>();
            for (Object item : collection) {
                if (item != null) out.add(String.valueOf(item).trim());
            }
            return out;
        }
        String text = String.valueOf(value).trim();
        if (text.isEmpty()) return List.of();
        return List.of(text.split("\\s*,\\s*"));
    }
}
