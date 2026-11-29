package de.augmentia.qoc.workflowrunner.factory.contractvalidator;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ContractValidatorTest {

    private final ContractValidator validator = new ContractValidator();

    @Test
    void validContracts() {
        Map<String, Object> input = Map.of(
            "contract_artifacts", List.of(
                Map.of("kind", "OPENAPI", "path", "src/openapi.yaml", "change_type", "ADDED", "breaking_change", false)
            ),
            "transaction_boundary_plan", Map.of("write_operations", List.of("create"))
        );
        var result = validator.validate(input);
        assertEquals("VALID", result.status());
    }

    @Test
    void missingArtifacts() {
        Map<String, Object> input = Map.of();
        var result = validator.validate(input);
        assertEquals("INVALID", result.status());
        assertFalse(result.errors().isEmpty());
    }

    @Test
    void nullInput() {
        var result = validator.validate(null);
        assertEquals("INVALID", result.status());
    }
}
