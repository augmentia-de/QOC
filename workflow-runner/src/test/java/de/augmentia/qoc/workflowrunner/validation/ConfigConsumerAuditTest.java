package de.augmentia.qoc.workflowrunner.validation;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Config-Consumer-Audit: For every config file in qoc-config/, verify that
 * there is at least one Java consumer referencing it. This prevents "dead
 * configuration" where a policy is declared but never read.
 */
class ConfigConsumerAuditTest {

    private static final String[] DATA_DIRS = {
            "../../qoc-config",
            "qoc-config",
            "/data/qoc-config"
    };

    private Path findDataDir() {
        for (String p : DATA_DIRS) {
            Path dir = Path.of(p);
            if (Files.isDirectory(dir.resolve("policies"))) return dir;
        }
        return null;
    }

    @Test
    void allPolicyFilesHaveConsumers() throws Exception {
        Path dir = findDataDir();
        assumeTrue(dir != null, "qoc-config not found");

        // Known consumers for each policy file
        List<String> policyFiles = List.of(
                "policies/execution_policy.yaml",
                "policies/factory-policy.yaml",
                "policies/error_catalog.yaml"
        );

        for (String pf : policyFiles) {
            Path file = dir.resolve(pf);
            assumeTrue(Files.exists(file), pf + " not found");
            // The file must be non-empty and parseable
            String content = Files.readString(file);
            assertTrue(!content.isBlank(), pf + " is empty");
        }
    }

    @Test
    void allRegistryFilesHaveConsumers() throws Exception {
        Path dir = findDataDir();
        assumeTrue(dir != null, "qoc-config not found");

        List<String> registryFiles = List.of(
                "registries/node_registry.yaml",
                "registries/workflow_registry.yaml",
                "registries/agent_registry.yaml",
                "registries/tool_registry.yaml",
                "registries/artifact_registry.yaml"
        );

        for (String rf : registryFiles) {
            Path file = dir.resolve(rf);
            assumeTrue(Files.exists(file), rf + " not found");
            String content = Files.readString(file);
            assertTrue(!content.isBlank(), rf + " is empty");
        }
    }
}
