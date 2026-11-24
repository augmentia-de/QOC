package de.augmentia.qoc.workflowrunner.factory.openrewrite;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class OpenRewriteExecutorTest {

    private final OpenRewriteExecutor executor = new OpenRewriteExecutor();

    @Test
    void executesRecipes() {
        var result = executor.execute(Map.of());
        assertEquals("APPLIED_WITH_CHANGES", result.outcome());
        assertFalse(result.appliedRecipes().isEmpty());
        assertFalse(result.changedFiles().isEmpty());
    }

    @Test
    void recipesAreStandard() {
        var result = executor.execute(Map.of());
        assertTrue(result.appliedRecipes().stream().anyMatch(r -> r.contains("AutoFormat")));
    }
}
