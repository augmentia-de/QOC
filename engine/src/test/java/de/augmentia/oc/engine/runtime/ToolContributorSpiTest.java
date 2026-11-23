package de.augmentia.oc.engine.runtime;

import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.contract.tool.ToolSnapshot;
import de.augmentia.oc.engine.core.wiring.ExtensionPorts;
import de.augmentia.oc.engine.core.wiring.StorageConfig;
import de.augmentia.oc.engine.core.wiring.StorageKind;
import de.augmentia.oc.engine.core.wiring.Stores;
import de.augmentia.oc.engine.core.wiring.ToolContributor;
import de.augmentia.oc.engine.core.wiring.ToolContributorContext;
import de.augmentia.oc.engine.core.wiring.ToolDependencies;
import de.augmentia.oc.engine.runtime.callback.AgentResolver;
import de.augmentia.oc.engine.runtime.callback.EventPublisher;
import de.augmentia.oc.engine.runtime.callback.TracerProvider;
import de.augmentia.oc.engine.testing.FakeFileSystem;
import de.augmentia.oc.engine.testing.FixedClock;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class ToolContributorSpiTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    private static QocEngine.EngineConfig config() {
        return new QocEngine.EngineConfig(1, 1, 1, false, 1, 1, false, false, 1,
                false, 1, false, "none", "generic", 1, 1, 0, 1);
    }

    private static Stores stores(FixedClock clock) {
        return de.augmentia.oc.engine.adapter.memory.MemoryStores.create(
                new de.augmentia.oc.engine.adapter.memory.RuntimeState(), clock, null);
    }

    private static final class TodoContributor implements ToolContributor {
        @Override
        public void register(ToolContributorContext context,
                            java.util.function.Consumer<ToolDefinition> sink) {
            sink.accept(de.augmentia.oc.engine.runtime.tool.meta.TodoTool.definition(
                    new de.augmentia.oc.engine.runtime.tool.meta.TodoTool()));
        }
    }

    @Test
    void customContributorRegistersItsTool() {
        FixedClock clock = new FixedClock(NOW);
        QocEngine engine = QocEngine.create(
                stores(clock), new StorageConfig(StorageKind.MEMORY), clock, false,
                null, config(), EventPublisher.noop(), AgentResolver.noop(),
                TracerProvider.noop(), ToolDependencies.none(), null,
                java.util.List.of(new TodoContributor()));

        assertThat(toolNames(engine.globalToolSnapshot())).contains("todowrite");
    }

    @Test
    void emptyContributorListRegistersNoTools() {
        FixedClock clock = new FixedClock(NOW);
        QocEngine engine = QocEngine.create(
                stores(clock), new StorageConfig(StorageKind.MEMORY), clock, false,
                null, config(), EventPublisher.noop(), AgentResolver.noop(),
                TracerProvider.noop(), ToolDependencies.none(), null,
                java.util.List.of());

        assertThat(engine.globalToolSnapshot().definitions()).isEmpty();
    }

    @Test
    void nullContributorsUseDefaultCoreContributor() {
        FixedClock clock = new FixedClock(NOW);
        QocEngine engine = QocEngine.create(
                stores(clock), new StorageConfig(StorageKind.MEMORY), clock, false,
                null, config(), EventPublisher.noop(), AgentResolver.noop(),
                TracerProvider.noop(), ToolDependencies.none(), null, null);

        assertThat(toolNames(engine.globalToolSnapshot()))
                .contains("process", "todowrite", "skill", "skill_list");
    }

    @Test
    void coreContributorRegistersFileToolsWhenFileSystemPresent() {
        FixedClock clock = new FixedClock(NOW);
        ToolDependencies deps = new ToolDependencies(
                new FakeFileSystem(), null, null, Path.of(".").toAbsolutePath(), null);
        QocEngine engine = QocEngine.create(
                stores(clock), new StorageConfig(StorageKind.MEMORY), clock, false,
                null, config(), EventPublisher.noop(), AgentResolver.noop(),
                TracerProvider.noop(), deps, null, null);

        assertThat(toolNames(engine.globalToolSnapshot()))
                .contains("read", "write", "edit", "glob", "grep", "patch");
    }

    private static java.util.List<String> toolNames(ToolSnapshot snapshot) {
        return snapshot.list().stream()
                .map(ToolDefinition::effectiveName)
                .toList();
    }
}
