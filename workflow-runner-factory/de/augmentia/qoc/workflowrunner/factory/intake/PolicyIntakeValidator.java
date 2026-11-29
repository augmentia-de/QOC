package de.augmentia.qoc.workflowrunner.factory.intake;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Deterministic policy intake validator.
 * Validates a job descriptor against execution policy rules.
 */
public final class PolicyIntakeValidator {

    public record Result(
            String outcome,
            String initialRiskTier,
            Map<String, Object> validatedJobDescriptor,
            List<String> missingFields,
            List<Map<String, Object>> policyViolations,
            String rationale
    ) {
        public Result {
            outcome = outcome == null ? "VALID" : outcome;
            initialRiskTier = initialRiskTier == null ? "LOW_RISK" : initialRiskTier;
            if (validatedJobDescriptor == null) validatedJobDescriptor = Map.of();
            else {
                Map<String, Object> copy = new java.util.LinkedHashMap<>();
                validatedJobDescriptor.forEach((k,v) -> { if (v != null) copy.put(k, v); });
                validatedJobDescriptor = Map.copyOf(copy);
            }
            missingFields = missingFields == null ? List.of() : List.copyOf(missingFields);
            policyViolations = policyViolations == null ? List.of() : List.copyOf(policyViolations);
            rationale = rationale == null ? "" : rationale;
        }
    }

    private static final List<String> REQUIRED_FIELDS = List.of(
            "job_id", "workflow_type", "target_repo", "target_branch",
            "build_tool", "target_java_version", "runtime_stack",
            "architecture_template_id", "service_spec_ref"
    );

    public Result validate(Map<String, Object> jobDescriptor) {
        List<String> missing = new ArrayList<>();
        List<Map<String, Object>> violations = new ArrayList<>();

        if (jobDescriptor == null) {
            return new Result("MISSING_INPUT", "LOW_RISK", Map.of(),
                    List.of("job_descriptor"), List.of(), "No job descriptor provided");
        }

        // Check required fields
        for (String field : REQUIRED_FIELDS) {
            if (!jobDescriptor.containsKey(field) || jobDescriptor.get(field) == null
                    || String.valueOf(jobDescriptor.get(field)).isBlank()) {
                missing.add(field);
            }
        }

        if (!missing.isEmpty()) {
            return new Result("MISSING_INPUT", "LOW_RISK", jobDescriptor,
                    missing, violations, "Missing required fields: " + missing);
        }

        // Policy checks
        String workflowType = String.valueOf(jobDescriptor.get("workflow_type"));
        if (!"GREENFIELD".equals(workflowType) && !"BROWNFIELD_EXTENSION".equals(workflowType)
                && !"MIGRATION".equals(workflowType)) {
            violations.add(Map.of("rule", "workflow_type", "message", "Supported types: GREENFIELD, BROWNFIELD_EXTENSION, MIGRATION"));
        }

        String runtimeStack = String.valueOf(jobDescriptor.get("runtime_stack"));
        int javaVersion = ((Number) jobDescriptor.get("target_java_version")).intValue();
        // Spring Boot 3.x requires Java 17+
        if ("SPRING_BOOT".equals(runtimeStack) && javaVersion < 17) {
            violations.add(Map.of("rule", "java_version", "message", "Spring Boot 3.x requires Java 17+"));
        }

        String dbProfile = String.valueOf(jobDescriptor.getOrDefault("db_engine_profile", "NONE"));
        boolean allowTestMod = Boolean.TRUE.equals(jobDescriptor.get("allow_existing_test_modification"));

        // Risk classification
        String riskTier = "LOW_RISK";
        if ("JAKARTA_EE".equals(runtimeStack)) riskTier = "MEDIUM_RISK";
        if (allowTestMod) riskTier = "HIGH_RISK";
        if (dbProfile != null && !"NONE".equals(dbProfile) && !"null".equals(dbProfile)) {
            if ("LOW_RISK".equals(riskTier)) riskTier = "MEDIUM_RISK";
        }

        if (!violations.isEmpty()) {
            return new Result("REJECTED_POLICY", riskTier, jobDescriptor,
                    List.of(), violations, "Policy violations: " + violations);
        }

        return new Result("VALID", riskTier, jobDescriptor, List.of(), List.of(),
                "Job descriptor valid. Risk tier: " + riskTier);
    }
}
