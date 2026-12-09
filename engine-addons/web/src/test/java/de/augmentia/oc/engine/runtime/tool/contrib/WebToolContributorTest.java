package de.augmentia.oc.engine.runtime.tool.contrib;

import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.wiring.Stores;
import de.augmentia.oc.engine.core.wiring.ToolContributorContext;
import de.augmentia.oc.engine.core.wiring.ToolDependencies;
import de.augmentia.oc.engine.testing.FixedClock;
import de.augmentia.oc.engine.testing.ScriptedHttp;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class WebToolContributorTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    void registersWebToolsWhenHttpTransportPresent() {
        Stores stores = de.augmentia.oc.engine.adapter.memory.MemoryStores.create(
                new de.augmentia.oc.engine.adapter.memory.RuntimeState(),
                new FixedClock(NOW), null);
        ToolContributorContext context = new ToolContributorContext(
                stores, new ToolDependencies(null, null, new ScriptedHttp(),
                        Path.of(".").toAbsolutePath(), null),
                de.augmentia.oc.engine.core.wiring.ExtensionPorts.defaults(),
                Path.of(".").toAbsolutePath(), request -> { });

        WebToolContributor contributor = new WebToolContributor();
        List<ToolDefinition> registered = new java.util.ArrayList<>();
        contributor.register(context, registered::add);

        assertThat(registered).extracting(ToolDefinition::effectiveName)
                .containsExactlyInAnyOrder("webfetch", "securerest", "websearch");
    }

    @Test
    void registersNothingWithoutHttpTransport() {
        Stores stores = de.augmentia.oc.engine.adapter.memory.MemoryStores.create(
                new de.augmentia.oc.engine.adapter.memory.RuntimeState(),
                new FixedClock(NOW), null);
        ToolContributorContext context = new ToolContributorContext(
                stores, ToolDependencies.none(),
                de.augmentia.oc.engine.core.wiring.ExtensionPorts.defaults(),
                Path.of(".").toAbsolutePath(), request -> { });

        WebToolContributor contributor = new WebToolContributor();
        List<ToolDefinition> registered = new java.util.ArrayList<>();
        contributor.register(context, registered::add);

        assertThat(registered).isEmpty();
    }
}
