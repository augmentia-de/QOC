package de.augmentia.qoc.workflowrunner.factory.gate;

import de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Workspace option compatibility for string and envelope-shaped inputs. */
class GateOptionsTest {

    @Test
    void workspaceObjectUsesRepoPath() {
        Map<String, Object> options = Map.of("workspace",
                Map.of("repo_path", "/tmp/qoc-workspace", "branch", "main"));

        assertEquals(Path.of("/tmp/qoc-workspace").toAbsolutePath().normalize(),
                GateOptions.workspace(options));
        assertEquals("/tmp/qoc-workspace", GateOptions.workspaceString(options, "workspace"));
        assertEquals(Path.of("/tmp/qoc-workspace").toAbsolutePath().normalize(),
                NodeDispatchHelper.workspace(options));
    }

    @Test
    void legacyStringWorkspaceStillWorks() {
        Map<String, Object> options = Map.of("workspace_path", "/tmp/qoc-legacy");

        assertEquals(Path.of("/tmp/qoc-legacy").toAbsolutePath().normalize(),
                GateOptions.workspace(options));
        assertEquals("/tmp/qoc-legacy", GateOptions.workspaceString(options, "workspace_path"));
        assertEquals(Path.of("/tmp/qoc-legacy").toAbsolutePath().normalize(),
                NodeDispatchHelper.workspace(options));
    }
}
