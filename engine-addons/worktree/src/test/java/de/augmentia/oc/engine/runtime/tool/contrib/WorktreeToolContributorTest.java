package de.augmentia.oc.engine.runtime.tool.contrib;

import de.augmentia.oc.engine.core.contract.permission.PermissionGate;
import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.port.world.ProcessRunner;
import de.augmentia.oc.engine.core.wiring.Stores;
import de.augmentia.oc.engine.core.wiring.ToolContributorContext;
import de.augmentia.oc.engine.core.wiring.ToolDependencies;
import de.augmentia.oc.engine.testing.FakeProcess;
import de.augmentia.oc.engine.testing.FixedClock;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class WorktreeToolContributorTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    private static Stores stores(FixedClock clock) {
        return de.augmentia.oc.engine.adapter.memory.MemoryStores.create(
                new de.augmentia.oc.engine.adapter.memory.RuntimeState(), clock, null);
    }

    @Test
    void registersWorktreeToolsWhenEnabledAndGitAvailable() {
        String previous = System.getProperty("engine.worktree.enabled");
        try {
            System.setProperty("engine.worktree.enabled", "true");
            FakeProcess runner = new FakeProcess(
                    new ProcessRunner.Exit(0, "git version 2.43.0", "", false),
                    new ProcessRunner.Exit(0, "true", "", false));
            Stores stores = stores(new FixedClock(NOW));
            ToolContributorContext context = new ToolContributorContext(
                    stores,
                    new ToolDependencies(null, runner, null, Path.of(".").toAbsolutePath(), null),
                    de.augmentia.oc.engine.core.wiring.ExtensionPorts.defaults(),
                    Path.of(".").toAbsolutePath().normalize(),
                    (PermissionGate) request -> { });

            WorktreeToolContributor contributor = new WorktreeToolContributor();
            List<ToolDefinition> registered = new java.util.ArrayList<>();
            contributor.register(context, registered::add);

            assertThat(registered).extracting(ToolDefinition::effectiveName)
                    .containsExactlyInAnyOrder("git_worktree_create", "git_worktree_list", "git_worktree_remove");
        } finally {
            if (previous == null) System.clearProperty("engine.worktree.enabled");
            else System.setProperty("engine.worktree.enabled", previous);
        }
    }

    @Test
    void registersNothingWhenDisabled() {
        String previous = System.getProperty("engine.worktree.enabled");
        try {
            System.setProperty("engine.worktree.enabled", "false");
            FakeProcess runner = new FakeProcess(
                    new ProcessRunner.Exit(0, "git version 2.43.0", "", false),
                    new ProcessRunner.Exit(0, "true", "", false));
            Stores stores = stores(new FixedClock(NOW));
            ToolContributorContext context = new ToolContributorContext(
                    stores,
                    new ToolDependencies(null, runner, null, Path.of(".").toAbsolutePath(), null),
                    de.augmentia.oc.engine.core.wiring.ExtensionPorts.defaults(),
                    Path.of(".").toAbsolutePath().normalize(),
                    (PermissionGate) request -> { });

            WorktreeToolContributor contributor = new WorktreeToolContributor();
            List<ToolDefinition> registered = new java.util.ArrayList<>();
            contributor.register(context, registered::add);

            assertThat(registered).isEmpty();
        } finally {
            if (previous == null) System.clearProperty("engine.worktree.enabled");
            else System.setProperty("engine.worktree.enabled", previous);
        }
    }

    @Test
    void registersNothingWithoutGit() {
        String previous = System.getProperty("engine.worktree.enabled");
        try {
            System.setProperty("engine.worktree.enabled", "true");
            FakeProcess runner = new FakeProcess(
                    new ProcessRunner.Exit(1, "", "no git", false));
            Stores stores = stores(new FixedClock(NOW));
            ToolContributorContext context = new ToolContributorContext(
                    stores,
                    new ToolDependencies(null, runner, null, Path.of(".").toAbsolutePath(), null),
                    de.augmentia.oc.engine.core.wiring.ExtensionPorts.defaults(),
                    Path.of(".").toAbsolutePath().normalize(),
                    (PermissionGate) request -> { });

            WorktreeToolContributor contributor = new WorktreeToolContributor();
            List<ToolDefinition> registered = new java.util.ArrayList<>();
            contributor.register(context, registered::add);

            assertThat(registered).isEmpty();
        } finally {
            if (previous == null) System.clearProperty("engine.worktree.enabled");
            else System.setProperty("engine.worktree.enabled", previous);
        }
    }
}
