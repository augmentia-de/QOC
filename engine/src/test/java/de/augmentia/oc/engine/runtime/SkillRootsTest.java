package de.augmentia.oc.engine.runtime;

import de.augmentia.oc.engine.runtime.skill.SkillRoots;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SkillRootsTest {

    private final Path workspace = Path.of("/tmp/qoc-skill-roots");

    @Test
    void workspaceOnlyReadsOnlyTheSkillsDirectory() {
        List<Path> roots = SkillRoots.resolve(workspace, true, true, true, true,
                "/opt/qoc-config", List.of("extra/skills"), "/another/root");

        assertThat(roots).containsExactly(workspace.resolve("skills"));
    }

    @Test
    void normalModeKeepsWorkspaceQocConfigAndExtraRootsInOrder() {
        List<Path> roots = SkillRoots.resolve(workspace, false, true, false, true,
                "/opt/qoc-config", List.of("extra/skills"), "/another/root");

        assertThat(roots).containsExactly(
                workspace.resolve("skill"),
                workspace.resolve("skills"),
                workspace.resolve(".opencode/skills"),
                Path.of("/opt/qoc-config/skills"),
                Path.of("/opt/qoc-config/.opencode/skills"),
                workspace.resolve("extra/skills"),
                Path.of("/another/root"));
    }

    @Test
    void workspaceOnlyWinsOverAllOtherSwitches() {
        List<Path> roots = SkillRoots.resolve(workspace, true, false, true, true,
                "/opt/qoc-config", List.of("extra/skills"), "/another/root");

        assertThat(roots).containsExactly(workspace.resolve("skills"));
    }
}
