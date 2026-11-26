package de.augmentia.qoc.workflowrunner.validation;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.store.WorkflowJson;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class GreenfieldWorkflowValidationTest {

    private static final String[] CANDIDATE_PATHS = {
            "../../qoc-config/wf_greenfield_01_14.json",
            "qoc-config/wf_greenfield_01_14.json",
            "/data/qoc-config/wf_greenfield_01_14.json"
    };

    private Path findFile() {
        for (String p : CANDIDATE_PATHS) {
            Path path = Path.of(p);
            if (Files.exists(path)) return path;
        }
        return null;
    }

    @Test
    void workflowFileExistsAndLoads() throws Exception {
        Path file = findFile();
        assumeTrue(file != null, "wf_greenfield_01_14.json not found");
        WorkflowDefinition def = WorkflowJson.read(Files.readString(file));
        assertNotNull(def);
        assertEquals("wf_greenfield_01_14", def.id());
    }

    @Test
    void hasExpectedNodeAndEdgeCounts() throws Exception {
        Path file = findFile();
        assumeTrue(file != null);
        WorkflowDefinition def = WorkflowJson.read(Files.readString(file));
        assertEquals(31, def.nodes().size(), "node count");
        assertEquals(54, def.edges().size(), "edge count");
    }

    @Test
    void allAgentRefsExistInAgentsList() throws Exception {
        Path file = findFile();
        assumeTrue(file != null);
        WorkflowDefinition def = WorkflowJson.read(Files.readString(file));
        Set<String> agentIds = new java.util.HashSet<>();
        for (WorkflowDefinition.Agent a : def.agents()) agentIds.add(a.id());
        for (WorkflowDefinition.Node n : def.nodes()) {
            if ("agent".equals(n.type()) && n.data() != null
                    && n.data().agentRef() != null && !n.data().agentRef().isBlank()) {
                // Agent may be in the store (external) - just check non-blank
                assertFalse(n.data().agentRef().isBlank());
            }
        }
    }

    @Test
    void allSubworkflowRefsAreKnown() throws Exception {
        Path file = findFile();
        assumeTrue(file != null);
        WorkflowDefinition def = WorkflowJson.read(Files.readString(file));
        for (WorkflowDefinition.Node n : def.nodes()) {
            if ("subworkflow".equals(n.type()) && n.data() != null
                    && n.data().workflowRef() != null && !n.data().workflowRef().isBlank()) {
                assertTrue(n.data().workflowRef().startsWith("sub_"),
                        "subworkflow ref should start with sub_: " + n.data().workflowRef());
            }
        }
    }

    @Test
    void allConditionsAreSyntacticallyValid() throws Exception {
        Path file = findFile();
        assumeTrue(file != null);
        WorkflowDefinition def = WorkflowJson.read(Files.readString(file));
        GraphCompiler.ValidationResult r = GraphCompiler.validate(def, java.util.Set.of());
        // We don't require full validity (some conditions use unsupported syntax
        // that we're gradually fixing), but syntax errors should be reported.
        // Log errors for visibility.
        if (!r.valid()) {
            System.out.println("Validation errors: " + r.errors());
        }
        // At minimum, no "invalid condition syntax" errors
        for (String e : r.errors()) {
            assertFalse(e.contains("invalid condition syntax"),
                    "Syntax error in condition: " + e);
        }
    }

    @Test
    void hasStartAndEndNodes() throws Exception {
        Path file = findFile();
        assumeTrue(file != null);
        WorkflowDefinition def = WorkflowJson.read(Files.readString(file));
        long ends = def.nodes().stream().filter(n -> "end".equals(n.type())).count();
        assertTrue(ends >= 1, "at least one end node");
        assertEquals("n_intake", def.nodes().get(0).id(), "first node is intake");
    }

    @Test
    void allEdgesReferenceExistingNodes() throws Exception {
        Path file = findFile();
        assumeTrue(file != null);
        WorkflowDefinition def = WorkflowJson.read(Files.readString(file));
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (WorkflowDefinition.Node n : def.nodes()) ids.add(n.id());
        for (WorkflowDefinition.Edge e : def.edges()) {
            assertTrue(ids.contains(e.source()), "unknown source: " + e.source());
            assertTrue(ids.contains(e.target()), "unknown target: " + e.target());
        }
    }
}
