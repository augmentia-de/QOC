package de.augmentia.qoc.workflowrunner.validation;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.store.WorkflowJson;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class SubBlockerRecoveryValidationTest {
    @Test
    void validates() throws Exception {
        Path p = Path.of("../../qoc-config/workflows/sub_blocker_and_error_recovery.json");
        assumeTrue(Files.exists(p));
        WorkflowDefinition def = WorkflowJson.read(Files.readString(p));
        GraphCompiler.ValidationResult r = GraphCompiler.validate(def, java.util.Set.of());
        System.out.println("ERRORS: " + r.errors());
        assertTrue(r.valid(), r.errors().toString());
    }
}
