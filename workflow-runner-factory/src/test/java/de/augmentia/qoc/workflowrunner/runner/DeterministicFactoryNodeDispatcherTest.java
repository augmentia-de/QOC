package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.qoc.workflowrunner.model.GlobalStatus;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.validation.GraphCompiler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class DeterministicFactoryNodeDispatcherTest {

    @TempDir
    Path workspace;

    private static WorkflowDefinition definition(WorkflowDefinition.Node... nodes) {
        return new WorkflowDefinition("wf", "wf", "1.0", "draft",
                List.of(nodes), List.of(), List.of(), "owner", "");
    }

    private static WorkflowDefinition.Node node(String id, String type, Map<String, Object> args) {
        WorkflowDefinition.NodeData data = new WorkflowDefinition.NodeData(
                id, "", false, "human", 3, "", List.of(), "all", null,
                List.of(), "", "", null, "", "", args, null);
        return new WorkflowDefinition.Node(id, type, new WorkflowDefinition.Point(0, 0), data);
    }

    @Test
    void patchApplierIsDispatched() throws Exception {
        Path file = workspace.resolve("src/main/java/demo/Hello.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "class Hello {}\n");
        String patch = """
                --- a/src/main/java/demo/Hello.java
                +++ b/src/main/java/demo/Hello.java
                @@ -1 +1 @@
                -class Hello {}
                +class Hello { int value; }
                """;
        WorkflowDefinition.Node node = node("patch", "patch_applier", Map.of(
                "workspace_path", workspace.toString(),
                "candidate_patch", patch,
                "path_allowlist", List.of("src/main/java/**")));

        NodeResult result = new DefaultNodeDispatcher(null, null, null)
                .dispatch(node, definition(node), new WorkflowContext(), "");

        assertEquals(NodeResult.Status.COMPLETED, result.status());
        assertEquals(GlobalStatus.SUCCESS_WITH_CHANGES, result.globalStatus());
        assertEquals("PATCH_APPLIED", result.structured().get("outcome"));
        assertTrue(Files.readString(file).contains("int value"));
    }

    @Test
    void patchApplierAcceptsPatchFromNodeInput() throws Exception {
        Path file = workspace.resolve("src/main/java/demo/Hello.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "class Hello {}\n");
        String patch = """
                --- a/src/main/java/demo/Hello.java
                +++ b/src/main/java/demo/Hello.java
                @@ -1 +1 @@
                -class Hello {}
                +class Hello { int value; }
                """;
        WorkflowDefinition.Node node = node("patch", "node_patch_applier",
                Map.of("workspace_path", workspace.toString()));

        NodeResult result = new DefaultNodeDispatcher(null, null, null)
                .dispatch(node, definition(node), new WorkflowContext(), patch);

        assertEquals(NodeResult.Status.COMPLETED, result.status());
        assertEquals("PATCH_APPLIED", result.structured().get("outcome"));
        assertTrue(Files.readString(file).contains("int value"));
    }

    @Test
    void testIntegritySnapshotIsDispatched() throws Exception {
        Path test = workspace.resolve("src/test/java/demo/ExampleTest.java");
        Files.createDirectories(test.getParent());
        Files.writeString(test, "class ExampleTest { @Test void a() {} }\n");
        WorkflowDefinition.Node node = node("snapshot", "node_test_integrity_snapshot",
                Map.of("workspace_path", workspace.toString()));

        NodeResult result = new DefaultNodeDispatcher(null, null, null)
                .dispatch(node, definition(node), new WorkflowContext(), "");

        assertEquals(NodeResult.Status.COMPLETED, result.status());
        assertEquals(GlobalStatus.SUCCESS, result.globalStatus());
        assertEquals("SNAPSHOT_CREATED", result.structured().get("outcome"));
        assertEquals(1, result.structured().get("active_test_count"));
        assertTrue(Files.isRegularFile(workspace.resolve("test_integrity_baseline.json")));
    }

    @Test
    void scaffolderIsDispatched() {
        WorkflowDefinition.Node node = node("scaffold", "deterministic_scaffolder", Map.of(
                "workspace_path", workspace.toString(),
                "template_id", "quarkus-service",
                "service_name", "orders",
                "base_package", "com.example.orders"));
        WorkflowDefinition def = definition(node);

        NodeResult result = new DefaultNodeDispatcher(null, null, null)
                .dispatch(node, def, new WorkflowContext(), "");

        assertEquals(NodeResult.Status.COMPLETED, result.status());
        assertEquals(GlobalStatus.SUCCESS_WITH_CHANGES, result.globalStatus());
        assertEquals("SCAFFOLDED", result.structured().get("outcome"));
        assertTrue(Files.isRegularFile(workspace.resolve("pom.xml")));
        assertTrue(Files.isRegularFile(workspace.resolve("src/main/java/com/example/orders/Application.java")));
    }

    @Test
    void graphCompilerAcceptsDeterministicNodeTypes() {
        WorkflowDefinition.Node start = node("start", "start", Map.of());
        WorkflowDefinition.Node patch = node("patch", "patch_applier", Map.of());
        WorkflowDefinition.Node snapshot = node("snapshot", "test_integrity_snapshot", Map.of());
        WorkflowDefinition.Node scaffold = node("scaffold", "deterministic_scaffolder", Map.of());
        WorkflowDefinition.Node end = node("end", "end", Map.of());
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0", "draft",
                List.of(start, patch, snapshot, scaffold, end),
                List.of(
                        new WorkflowDefinition.Edge("e1", "start", "patch", "default", ""),
                        new WorkflowDefinition.Edge("e2", "patch", "snapshot", "default", ""),
                        new WorkflowDefinition.Edge("e3", "snapshot", "scaffold", "default", ""),
                        new WorkflowDefinition.Edge("e4", "scaffold", "end", "default", "")
                ), List.of(), "owner", "");

        GraphCompiler.ValidationResult result = GraphCompiler.validate(def);

        assertTrue(result.valid(), () -> String.join("; ", result.errors()));
    }

    @Test
    void recoveryApplierIsDispatched() {
        WorkflowDefinition.Node node = node("recovery-1", "recovery_applier", Map.of());
        NodeResult result = new DefaultNodeDispatcher(null, null, null)
                .dispatch(node, definition(node), new WorkflowContext(),
                        "{\"recovery_plan\":{\"increment_id\":\"INC-01\",\"mutations\":{}},\"recovery_count\":0}");
        assertEquals(NodeResult.Status.COMPLETED, result.status());
        assertEquals("RESCOPED", result.structured().get("outcome"));
    }
}
