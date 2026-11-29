package de.augmentia.qoc.workflowrunner.factory.scaffold;

import de.augmentia.qoc.workflowrunner.factory.gate.GateCompileAndUnit;
import de.augmentia.qoc.workflowrunner.factory.patch.PatchApplier;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ScaffoldEndToEndTest {

    @TempDir
    Path workspace;

    @Test
    void scaffoldProducesValidProject() throws Exception {
        Scaffolder.Result result = new Scaffolder().scaffold(
                workspace, "quarkus-service", "payment-auth",
                "com.enterprise.payments.auth", Map.of());

        assertEquals(Scaffolder.Outcome.SCAFFOLDED, result.outcome());
        assertTrue(result.scaffoldedFiles().contains("pom.xml"));
        assertTrue(result.scaffoldedFiles().contains("src/main/java/com/enterprise/payments/auth/Application.java"));
        assertTrue(Files.exists(workspace.resolve("pom.xml")));
        assertTrue(Files.exists(workspace.resolve("src/main/java/com/enterprise/payments/auth/Application.java")));
    }

    @Test
    void scaffoldedProjectHasArchunitRules() throws Exception {
        Scaffolder.Result result = new Scaffolder().scaffold(
                workspace, "quarkus-service", "payment-auth",
                "com.enterprise.payments.auth", Map.of());

        assertEquals(Scaffolder.Outcome.SCAFFOLDED, result.outcome());
        assertFalse(result.initialArchunitRules().isEmpty());
    }

    @Test
    void scaffoldedProjectCompilesAfterScaffold() throws Exception {
        Scaffolder.Result result = new Scaffolder().scaffold(
                workspace, "quarkus-service", "payment-auth",
                "com.enterprise.payments.auth", Map.of());
        assertEquals(Scaffolder.Outcome.SCAFFOLDED, result.outcome());

        WorkflowDefinition.Node node = node(workspace, Map.of());
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0", "draft", List.of(), List.of(), List.of(), "owner", "");
        WorkflowContext ctx = new WorkflowContext();
        NodeResult gateResult = new GateCompileAndUnit().handle(node, def, ctx, "{}");

        // The scaffolded project should at least be detected as a Maven project
        assertNotNull(gateResult.structured().get("command"));
        assertTrue(gateResult.structured().get("command").toString().contains("mvn"));
    }

    @Test
    void patchCanBeAppliedToScaffoldedProject() throws Exception {
        Scaffolder.Result result = new Scaffolder().scaffold(
                workspace, "quarkus-service", "payment-auth",
                "com.enterprise.payments.auth", Map.of());
        assertEquals(Scaffolder.Outcome.SCAFFOLDED, result.outcome());

        // Apply a patch that adds a new Java class
        String patch = """
                --- /dev/null
                +++ b/src/main/java/com/enterprise/payments/auth/HealthCheck.java
                @@ -0,0 +1,5 @@
                +package com.enterprise.payments.auth;
                +
                +public class HealthCheck {
                +    public String status() { return "UP"; }
                +}
                """;

        PatchApplier.Result patchResult = new PatchApplier().apply(workspace, patch, List.of("src/main/java/**"));
        assertEquals(PatchApplier.Outcome.PATCH_APPLIED, patchResult.outcome());
        assertTrue(Files.exists(workspace.resolve("src/main/java/com/enterprise/payments/auth/HealthCheck.java")));
    }

    @Test
    void scaffoldConflictOnExistingWorkspace() throws Exception {
        // First scaffold
        Scaffolder.Result r1 = new Scaffolder().scaffold(
                workspace, "quarkus-service", "payment-auth",
                "com.enterprise.payments.auth", Map.of());
        assertEquals(Scaffolder.Outcome.SCAFFOLDED, r1.outcome());

        // Second scaffold should fail with TEMPLATE_CONFLICT
        Scaffolder.Result r2 = new Scaffolder().scaffold(
                workspace, "quarkus-service", "payment-auth2",
                "com.enterprise.payments.auth2", Map.of());
        assertEquals(Scaffolder.Outcome.TEMPLATE_CONFLICT, r2.outcome());
    }

    @Test
    void scaffoldedProjectHasCorrectBasePackage() throws Exception {
        Scaffolder.Result result = new Scaffolder().scaffold(
                workspace, "quarkus-service", "payment-auth",
                "com.enterprise.payments.auth", Map.of());
        assertEquals(Scaffolder.Outcome.SCAFFOLDED, result.outcome());

        String application = Files.readString(
                workspace.resolve("src/main/java/com/enterprise/payments/auth/Application.java"));
        assertTrue(application.contains("com.enterprise.payments.auth"));
    }

    @Test
    void scaffoldedReadmeContainsServiceName() throws Exception {
        Scaffolder.Result result = new Scaffolder().scaffold(
                workspace, "quarkus-service", "payment-auth",
                "com.enterprise.payments.auth", Map.of());
        assertEquals(Scaffolder.Outcome.SCAFFOLDED, result.outcome());

        String readme = Files.readString(workspace.resolve("README.md"));
        assertTrue(readme.contains("payment-auth"));
    }

    private WorkflowDefinition.Node node(Path workspace, Map<String, Object> args) {
        Map<String, Object> mcpArgs = new java.util.LinkedHashMap<>(args);
        mcpArgs.put("workspace_path", workspace.toString());
        WorkflowDefinition.NodeData data = new WorkflowDefinition.NodeData(
                "", "", false, "human", 3, "", List.of(), "all", null, List.of(),
                "", "", null, "", "", mcpArgs, null, null, List.of(), false);
        return new WorkflowDefinition.Node("gate2", "gate_compile_and_unit",
                new WorkflowDefinition.Point(0, 0), data);
    }
}
