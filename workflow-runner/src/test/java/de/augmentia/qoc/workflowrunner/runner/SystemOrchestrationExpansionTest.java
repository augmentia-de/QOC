package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.store.InMemoryWorkflowStore;
import de.augmentia.qoc.workflowrunner.store.WorkflowJson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Expands the real Debezium orchestration and checks scoping/propagation. */
class SystemOrchestrationExpansionTest {

    private InMemoryWorkflowStore store;

    @BeforeEach
    void loadWorkflows() throws Exception {
        store = new InMemoryWorkflowStore();
        Path dir = Path.of("..", "qoc-config", "workflows");
        try (Stream<Path> files = Files.list(dir)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                WorkflowDefinition def = WorkflowJson.read(Files.readString(file));
                if (def != null && def.id() != null && !def.id().isBlank()) {
                    store.save(def.id(), def);
                }
            }
        }
    }

    @Test
    void fastProbeRoutesUnitTestFailuresBackToTestAuthoring() throws Exception {
        WorkflowDefinition greenfield = store.get("wf_greenfield");
        WorkflowDefinition expanded = new SubWorkflowExpander(store).expand(greenfield);
        var testRepair = expanded.edges().stream()
                .filter(e -> e.source().equals("n_fast_probe") && e.target().equals("n_tests/start"))
                .findFirst().orElseThrow();
        assertTrue(testRepair.condition().contains("FAIL_UNIT_TEST"),
                "fast probe must route unit-test failures back to test authoring: "
                        + testRepair.condition());
        assertTrue(expanded.edges().stream().anyMatch(e ->
                e.source().equals("n_tests/end") && e.target().equals("n_fast_probe")));
    }

    @Test
    void expandsNestedReferencesAndPropagatesServiceWorkspace() throws Exception {
        WorkflowDefinition root = store.get("wf_system_orchestration_debezium");
        assumeTrue(root != null, "orchestration workflow is archived in this config");
        WorkflowDefinition expanded = new SubWorkflowExpander(store).expand(root);

        WorkflowDefinition.Node start = expanded.nodes().stream()
                .filter(n -> n.id().equals("sub_payment_service/start"))
                .findFirst().orElseThrow();
        Object input = start.data().args().get("input");
        assertTrue(input instanceof Map<?, ?>, "start input must be the configured job descriptor");
        String spec = String.valueOf(((Map<?, ?>) input).get("spec"));
        assertTrue(spec.contains("${sub_spec_authoring/end.output.content}"),
                "spec template must target the expanded exit node: " + spec);

        WorkflowDefinition.Node scaffold = expanded.nodes().stream()
                .filter(n -> n.id().equals("sub_payment_service/n_scaffold"))
                .findFirst().orElseThrow();
        // The core service deliberately uses the run workspace so agent file
        // tools and deterministic nodes see the same files.
        assertEquals("payment-service", scaffold.data().args().get("service_name"));
        assertEquals("com.example.payment", scaffold.data().args().get("base_package"));

        WorkflowDefinition.Node gate = expanded.nodes().stream()
                .filter(n -> n.id().equals("sub_verification/gate1"))
                .findFirst().orElseThrow();
        assertEquals(null, gate.data().args().get("workspace_path"));

        WorkflowDefinition.Node testWriter = expanded.nodes().stream()
                .filter(n -> n.id().equals("sub_payment_service/n_tests/write_tests"))
                .findFirst().orElseThrow();
        assertTrue(testWriter.data().contextRefs().contains("sub_payment_service/n_slicer"),
                "nested agents must inherit the parent context refs: "
                        + testWriter.data().contextRefs());
        assertTrue(testWriter.data().contextRefs().contains("sub_payment_service/n_build_loop"));

        WorkflowDefinition.Node specWriter = expanded.nodes().stream()
                .filter(n -> n.id().equals("sub_spec_authoring/write_spec"))
                .findFirst().orElseThrow();
        assertEquals("${sub_spec_authoring/start.output}", specWriter.data().args().get("content"));
        assertTrue(expanded.edges().stream().anyMatch(e ->
                        e.source().equals("sub_spec_authoring/hitl_review")
                                && e.target().equals("sub_spec_authoring/write_spec")),
                "spec review must write the spec after HITL approval");
    }
}
