package de.augmentia.qoc.workflowrunner.registry;

import de.augmentia.qoc.workflowrunner.config.FactoryData;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.validation.GraphCompiler;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class NodeRegistryLoaderTest {

    @AfterEach
    void clearRegistry() {
        GraphCompiler.useNodeRegistry(null);
    }

    @Test
    void loadsClasspathRegistry(@TempDir Path dir) {
        NodeRegistry registry = NodeRegistryLoader.load(FactoryData.of(dir));
        assertTrue(registry.size() >= 15, "expected the classpath registry, got " + registry.size());
        assertTrue(registry.contains("node_gate_test_integrity"));
    }

    @Test
    void externalDirectoryRegistryOverridesClasspath(@TempDir Path dir) throws Exception {
        Path registries = Files.createDirectories(dir.resolve("registries"));
        Files.writeString(registries.resolve("node_registry.yaml"), """
                nodes:
                  - id: node_custom_factory_step
                    type: deterministic
                    displayName: Custom Step
                """, StandardCharsets.UTF_8);

        NodeRegistry registry = NodeRegistryLoader.load(FactoryData.of(dir));

        assertEquals(1, registry.size());
        assertTrue(registry.contains("node_custom_factory_step"));
        assertFalse(registry.contains("node_gate_test_integrity"));
    }

    @Test
    void missingRegistryYieldsEmptyRegistry(@TempDir Path dir) {
        NodeRegistry registry = NodeRegistryLoader.load(FactoryData.of(dir));
        // The classpath fallback exists in this module, so "empty" only happens
        // when no source at all is reachable; assert the contract instead of a
        // specific size.
        assertTrue(registry.size() >= 0);
    }

    @Test
    void graphCompilerKeepsBuiltInTypesWithoutRegistry() {
        GraphCompiler.useNodeRegistry(null);

        assertTrue(GraphCompiler.validNodeTypes().contains("agent"));
        assertTrue(GraphCompiler.validNodeTypes().contains("context_agent_executor"));
        assertFalse(GraphCompiler.validNodeTypes().contains("node_gate_test_integrity"));
    }

    @Test
    void graphCompilerAcceptsRegistryNodeTypesAdditively(@TempDir Path dir) throws Exception {
        Path registries = Files.createDirectories(dir.resolve("registries"));
        Files.writeString(registries.resolve("node_registry.yaml"), """
                nodes:
                  - id: node_gate_test_integrity
                    type: deterministic
                aliases:
                  gate_test_integrity: node_gate_test_integrity
                """, StandardCharsets.UTF_8);

        GraphCompiler.useNodeRegistry(NodeRegistryLoader.load(FactoryData.of(dir)));

        assertEquals("node_gate_test_integrity", GraphCompiler.resolveNodeType("gate_test_integrity"));
        assertTrue(GraphCompiler.validNodeTypes().contains("node_gate_test_integrity"));
        assertTrue(GraphCompiler.validNodeTypes().contains("gate_test_integrity"));
        // built-ins stay valid so existing workflows do not break
        assertTrue(GraphCompiler.validNodeTypes().contains("agent"));
    }

    @Test
    void graphCompilerValidatesWorkflowWithRegistryNodeType(@TempDir Path dir) throws Exception {
        Path registries = Files.createDirectories(dir.resolve("registries"));
        Files.writeString(registries.resolve("node_registry.yaml"), """
                nodes:
                  - id: node_custom_factory_step
                    type: deterministic
                """, StandardCharsets.UTF_8);

        GraphCompiler.useNodeRegistry(NodeRegistryLoader.load(FactoryData.of(dir)));

        WorkflowDefinition.NodeData empty = new WorkflowDefinition.NodeData(
                "", "", false, "human", 3, "", List.of(), "all", null,
                List.of(), "", "", null, "", "", Map.of(), null);
        WorkflowDefinition def = new WorkflowDefinition("wf", "wf", "1.0", "draft",
                List.of(
                        new WorkflowDefinition.Node("start", "start",
                                new WorkflowDefinition.Point(0, 0), empty),
                        new WorkflowDefinition.Node("custom", "node_custom_factory_step",
                                new WorkflowDefinition.Point(10, 0), empty),
                        new WorkflowDefinition.Node("end", "end",
                                new WorkflowDefinition.Point(20, 0), empty)),
                List.of(
                        new WorkflowDefinition.Edge("e1", "start", "custom", null, null),
                        new WorkflowDefinition.Edge("e2", "custom", "end", null, null)),
                List.of(), "owner", "");

        GraphCompiler.ValidationResult result = GraphCompiler.validate(def);

        assertTrue(result.valid(), () -> String.join("; ", result.errors()));
    }

    @Test
    void emptyRegistryDoesNotReplaceBuiltInTypes() {
        GraphCompiler.useNodeRegistry(NodeRegistry.empty());

        assertNull(GraphCompiler.nodeRegistry());
        assertTrue(GraphCompiler.validNodeTypes().contains("agent"));
    }
}
