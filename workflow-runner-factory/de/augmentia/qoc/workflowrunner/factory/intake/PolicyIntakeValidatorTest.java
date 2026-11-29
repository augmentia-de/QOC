package de.augmentia.qoc.workflowrunner.factory.intake;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PolicyIntakeValidatorTest {

    private final PolicyIntakeValidator validator = new PolicyIntakeValidator();

    @Test
    void validGreenfieldJobDescriptor() {
        Map<String, Object> job = Map.of(
            "job_id", "wf-001",
            "workflow_type", "GREENFIELD",
            "target_repo", "https://example.com/repo",
            "target_branch", "main",
            "build_tool", "MAVEN",
            "target_java_version", 21,
            "runtime_stack", "SPRING_BOOT",
            "architecture_template_id", "tpl-spring-boot",
            "service_spec_ref", "docs/spec.md"
        );
        var result = validator.validate(job);
        assertEquals("VALID", result.outcome());
        assertEquals("LOW_RISK", result.initialRiskTier()); // no db_profile, SPRING_BOOT
    }

    @Test
    void missingRequiredFields() {
        Map<String, Object> job = Map.of("job_id", "wf-001");
        var result = validator.validate(job);
        assertEquals("MISSING_INPUT", result.outcome());
        assertTrue(result.missingFields().contains("workflow_type"));
    }

    @Test
    void nullJobDescriptor() {
        var result = validator.validate(null);
        assertEquals("MISSING_INPUT", result.outcome());
    }

    @Test
    void rejectedPolicyWrongWorkflowType() {
        Map<String, Object> job = Map.of(
            "job_id", "wf-001",
            "workflow_type", "INVALID_TYPE",
            "target_repo", "https://example.com/repo",
            "target_branch", "main",
            "build_tool", "MAVEN",
            "target_java_version", 21,
            "runtime_stack", "SPRING_BOOT",
            "architecture_template_id", "tpl",
            "service_spec_ref", "docs/spec.md"
        );
        var result = validator.validate(job);
        assertEquals("REJECTED_POLICY", result.outcome());
    }

    @Test
    void highRiskWhenAllowTestModification() {
        Map<String, Object> job = new java.util.LinkedHashMap<>();
        job.put("job_id", "wf-001");
        job.put("workflow_type", "GREENFIELD");
        job.put("target_repo", "https://example.com/repo");
        job.put("target_branch", "main");
        job.put("build_tool", "MAVEN");
        job.put("target_java_version", 21);
        job.put("runtime_stack", "SPRING_BOOT");
        job.put("architecture_template_id", "tpl");
        job.put("service_spec_ref", "docs/spec.md");
        job.put("allow_existing_test_modification", true);
        var result = validator.validate(job);
        assertEquals("VALID", result.outcome());
        assertEquals("HIGH_RISK", result.initialRiskTier());
    }

    @Test
    void springBootRequiresJava17() {
        Map<String, Object> job = new java.util.LinkedHashMap<>();
        job.put("job_id", "wf-001");
        job.put("workflow_type", "GREENFIELD");
        job.put("target_repo", "https://example.com/repo");
        job.put("target_branch", "main");
        job.put("build_tool", "MAVEN");
        job.put("target_java_version", 8);
        job.put("runtime_stack", "SPRING_BOOT");
        job.put("architecture_template_id", "tpl");
        job.put("service_spec_ref", "docs/spec.md");
        var result = validator.validate(job);
        assertEquals("REJECTED_POLICY", result.outcome());
    }
}
