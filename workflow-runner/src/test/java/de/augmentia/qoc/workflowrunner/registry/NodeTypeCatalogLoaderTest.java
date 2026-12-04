package de.augmentia.qoc.workflowrunner.registry;

import de.augmentia.qoc.workflowrunner.config.FactoryData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class NodeTypeCatalogLoaderTest {

    private static final String[] CONFIG_DIRS = {
            "../qoc-config", "qoc-config", "../../qoc-config", "/data/qoc-config"
    };

    private static Path findConfigDir() {
        for (String path : CONFIG_DIRS) {
            Path dir = Path.of(path);
            if (Files.isDirectory(dir.resolve("registries"))) return dir;
        }
        return null;
    }

    @Test
    void mergesBaseAndNodeTypeFragments(@TempDir Path dir) throws Exception {
        Path registries = Files.createDirectories(dir.resolve("registries"));
        Files.writeString(registries.resolve("node_registry.yaml"), """
                nodes:
                  - id: node_base
                    handler: base_handler
                    displayName: Base
                    defaults:
                      args:
                        method: GET
                aliases:
                  base_alias: node_base
                """, StandardCharsets.UTF_8);

        Path fragments = Files.createDirectories(registries.resolve("node_types"));
        Files.writeString(fragments.resolve("10-custom.yaml"), """
                nodes:
                  - id: node_preset
                    handler: rest_call
                    displayName: Preset
                    defaults:
                      args:
                        url: https://example.test
                    aliases: [preset_alias]
                """, StandardCharsets.UTF_8);

        NodeTypeCatalog catalog = NodeTypeCatalogLoader.load(FactoryData.of(dir), null);

        assertTrue(catalog.contains("node_base"));
        assertTrue(catalog.contains("node_preset"));
        assertEquals("node_preset", catalog.resolve("preset_alias"));
        assertEquals("rest_call", catalog.handlerOf("node_preset").orElseThrow());
        Object presetArgs = catalog.defaultsOf("node_preset").get("args");
        assertTrue(presetArgs instanceof java.util.Map<?, ?>, "preset args should be a map");
        assertEquals("https://example.test",
                ((java.util.Map<?, ?>) presetArgs).get("url"));
        assertEquals("base_handler", catalog.handlerOf("base_alias").orElseThrow());
    }

    @Test
    void duplicateIdAcrossFragmentsIsRejected(@TempDir Path dir) throws Exception {
        Path registries = Files.createDirectories(dir.resolve("registries"));
        Files.writeString(registries.resolve("node_registry.yaml"), """
                nodes:
                  - id: node_duplicate
                    handler: one
                """, StandardCharsets.UTF_8);
        Path fragments = Files.createDirectories(registries.resolve("node_types"));
        Files.writeString(fragments.resolve("duplicate.yaml"), """
                nodes:
                  - id: node_duplicate
                    handler: two
                """, StandardCharsets.UTF_8);

        assertThrows(IllegalStateException.class,
                () -> NodeTypeCatalogLoader.load(FactoryData.of(dir), null));
    }

    @Test
    void explicitOverrideWins(@TempDir Path dir) throws Exception {
        Path registries = Files.createDirectories(dir.resolve("registries"));
        Files.writeString(registries.resolve("node_registry.yaml"), """
                nodes:
                  - id: node_base
                    handler: base_handler
                    displayName: Base
                """, StandardCharsets.UTF_8);
        Path override = dir.resolve("override.yaml");
        Files.writeString(override, """
                nodes:
                  - id: node_base
                    handler: override_handler
                    displayName: Override
                """, StandardCharsets.UTF_8);

        NodeTypeCatalog catalog = NodeTypeCatalogLoader.load(FactoryData.of(dir), override);

        assertEquals("Override", catalog.descriptor("node_base").displayName());
        assertEquals("override_handler", catalog.handlerOf("node_base").orElseThrow());
    }

    @Test
    void loadsQocConfigPresetsWhenAvailable() {
        Path cfg = findConfigDir();
        assumeTrue(cfg != null, "qoc-config not found");
        NodeTypeCatalog catalog = NodeTypeCatalogLoader.load(FactoryData.of(cfg), null);

        assertEquals("node_http_request", catalog.handlerOf("node_http_json_request").orElseThrow());
        assertEquals("mcp_call", catalog.handlerOf("node_mcp_builtin_hash_check").orElseThrow());
        assertEquals("rest_call", catalog.handlerOf("node_rest_json_request").orElseThrow());
        assertEquals("node_json_extract", catalog.handlerOf("node_json_extract_status").orElseThrow());
        assertTrue(catalog.contains("mcp_call"));
        assertTrue(catalog.contains("rest_call"));
    }
}
