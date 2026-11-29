package de.augmentia.qoc.workflowrunner.factory.sharedassets;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SharedAssetDiscoveryTest {

    private final SharedAssetDiscovery discovery = new SharedAssetDiscovery();

    @Test
    void discoversAssets() {
        var result = discovery.discover(Map.of());
        assertEquals("ANALYZED", result.outcome());
        assertFalse(result.sharedLibraries().isEmpty());
        assertFalse(result.bomVersions().isEmpty());
        assertFalse(result.reuseCandidates().isEmpty());
    }

    @Test
    void bomVersionsContainJava() {
        var result = discovery.discover(Map.of());
        assertTrue(result.bomVersions().containsKey("java"));
    }

    @Test
    void sharedLibrariesHaveGav() {
        var result = discovery.discover(Map.of());
        for (var lib : result.sharedLibraries()) {
            assertTrue(lib.containsKey("gav"));
        }
    }
}
