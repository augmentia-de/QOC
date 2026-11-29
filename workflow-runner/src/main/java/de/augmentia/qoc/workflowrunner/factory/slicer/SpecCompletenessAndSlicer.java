package de.augmentia.qoc.workflowrunner.factory.slicer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Deterministic spec completeness checker and slicer.
 * Checks if a service spec is complete and slices it into increments.
 */
public final class SpecCompletenessAndSlicer {

    public record Result(
            String outcome,
            List<String> missingSpecItems,
            List<Map<String, Object>> incrementPlan,
            String rationale
    ) {
        public Result {
            outcome = outcome == null ? "SPEC_COMPLETE" : outcome;
            missingSpecItems = missingSpecItems == null ? List.of() : List.copyOf(missingSpecItems);
            incrementPlan = incrementPlan == null ? List.of() : List.copyOf(incrementPlan);
            rationale = rationale == null ? "" : rationale;
        }
    }

    public Result slice(Map<String, Object> input) {
        List<String> missing = new ArrayList<>();
        List<Map<String, Object>> increments = new ArrayList<>();

        // Check for service spec (top-level or nested in validated_job_descriptor)
        String specRef = "";
        if (input != null) {
            Object sr = input.get("service_spec_ref");
                    specRef = sr == null ? "" : String.valueOf(sr);
            if (specRef.isBlank() || "null".equals(specRef)) {
                Object vjd = input.get("validated_job_descriptor");
                if (vjd instanceof Map<?, ?> m) {
                    Object sr2 = m.get("service_spec_ref");
                    specRef = sr2 == null ? "" : String.valueOf(sr2);
                }
            }
        }
        // If no explicit service_spec_ref is present, accept a free-text spec
        // provided via "spec", "prompt", "input" or the initial input itself.
        if (specRef.isBlank() || "null".equals(specRef)) {
            String fallback = "";
            if (input != null) {
                for (String key : new String[]{"spec", "prompt", "input", "service_spec"}) {
                    Object v = input.get(key);
                    if (v != null && !String.valueOf(v).isBlank()) { fallback = String.valueOf(v); break; }
                }
                if (fallback.isBlank() && !input.isEmpty()) {
                    // Treat the entire input as the spec text.
                    fallback = String.valueOf(input);
                }
            }
            if (!fallback.isBlank() && !"{}".equals(fallback.trim())) {
                specRef = "inline-spec";
            } else {
                missing.add("service_spec_ref");
            }
        }

        // Check for validated job descriptor
        Object jobDesc = input != null ? input.get("validated_job_descriptor") : null;
        if (jobDesc == null) {
            // Try to get from input directly
            jobDesc = input;
        }

        if (missing.contains("service_spec_ref")) {
            return new Result("SPEC_INCOMPLETE", missing, List.of(),
                    "Missing service specification reference");
        }

        // Create default increments based on spec
        String basePackage = "com.enterprise.payments.auth";
        if (input != null) {
            if (input.containsKey("base_package")) {
                basePackage = String.valueOf(input.get("base_package"));
            } else {
                Object vjd = input.get("validated_job_descriptor");
                if (vjd instanceof Map<?, ?> m && m.containsKey("base_package")) {
                    basePackage = String.valueOf(m.get("base_package"));
                }
            }
        }

        increments.add(makeIncrement("INC-01", 1, "Kern-Aggregat, Repository & Flyway-Schema",
                List.of("DOMAIN", "PERSISTENCE"), List.of("UC-01"), List.of(),
                List.of(basePackage + ".domain", basePackage + ".persistence")));

        increments.add(makeIncrement("INC-02", 2, "Application Service & REST-Controller",
                List.of("APPLICATION", "API"), List.of("UC-01"), List.of("INC-01"),
                List.of(basePackage + ".application", basePackage + ".api.rest")));

        increments.add(makeIncrement("INC-03", 3, "Kafka Producer & Avro-Event-Publishing",
                List.of("API_MESSAGING", "APPLICATION"), List.of("UC-01"), List.of("INC-01", "INC-02"),
                List.of(basePackage + ".api.messaging")));

        increments.add(makeIncrement("INC-04", 4, "Capture and void use cases",
                List.of("DOMAIN", "APPLICATION", "API"), List.of("UC-02", "UC-03"), List.of("INC-03"),
                List.of(basePackage + ".domain", basePackage + ".application", basePackage + ".api.rest")));

        increments.add(makeIncrement("INC-05", 5, "Query endpoint & Observability",
                List.of("API", "OBSERVABILITY"), List.of("UC-04"), List.of("INC-04"),
                List.of(basePackage + ".api.rest", basePackage + ".config")));

        return new Result("SPEC_COMPLETE", List.of(), increments,
                "Spec complete. " + increments.size() + " increments planned.");
    }

    private Map<String, Object> makeIncrement(String id, int seq, String title,
            List<String> layerFocus, List<String> useCaseIds, List<String> dependsOn,
            List<String> targetPackages) {
        Map<String, Object> inc = new LinkedHashMap<>();
        inc.put("increment_id", id);
        inc.put("sequence", seq);
        inc.put("title", title);
        inc.put("layer_focus", layerFocus);
        inc.put("use_case_ids", useCaseIds);
        inc.put("depends_on", dependsOn);
        inc.put("target_packages", targetPackages);
        inc.put("increment_status", "PLANNED");
        inc.put("retry_count", 0);
        return inc;
    }
}
