package de.augmentia.oc.engine.runtime.tool.mcp;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class McpServerConfigTest {

    @Test
    void localDefaults() {
        var c = new McpServerConfig.Local("srv", List.of("echo"), null, null, false, false, 0, 0, 0);
        assertThat(c.name()).isEqualTo("srv");
        assertThat(c.startupTimeoutMs()).isEqualTo(10_000);
        assertThat(c.catalogTimeoutMs()).isEqualTo(10_000);
        assertThat(c.executionTimeoutMs()).isEqualTo(30_000);
        assertThat(c.command()).containsExactly("echo");
        assertThat(c.cwd()).isEmpty();
        assertThat(c.environment()).isEmpty();
    }

    @Test
    void localRejectsBlankName() {
        assertThatThrownBy(() -> new McpServerConfig.Local("", List.of(), "", Map.of(), false, false, 1, 1, 1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void remoteDefaults() {
        var c = new McpServerConfig.Remote("srv", "http://x", null, false, false, false, 0, 0, 0);
        assertThat(c.url()).isEqualTo("http://x");
        assertThat(c.startupTimeoutMs()).isEqualTo(10_000);
        assertThat(c.headers()).isEmpty();
    }

    @Test
    void remoteRejectsBlankUrl() {
        assertThatThrownBy(() -> new McpServerConfig.Remote("srv", "  ", Map.of(), false, false, false, 1, 1, 1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void remoteRejectsBlankName() {
        assertThatThrownBy(() -> new McpServerConfig.Remote("", "http://x", Map.of(), false, false, false, 1, 1, 1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void mcpFailure() {
        McpFailure failure = new McpFailure("msg");
        assertThat(failure.getMessage()).isEqualTo("msg");
        McpFailure withCause = new McpFailure("msg2", new RuntimeException("cause"));
        assertThat(withCause.getCause()).isNotNull();
    }

    @Test
    void mcpNeedsAuth() {
        McpNeedsAuth auth = new McpNeedsAuth("auth");
        assertThat(auth).isInstanceOf(McpFailure.class);
        assertThat(auth.getMessage()).isEqualTo("auth");
    }

    @Test
    void mcpServerStatus() {
        assertThat(McpServerStatus.values()).contains(McpServerStatus.CONNECTED, McpServerStatus.NEEDS_AUTH);
    }

    @Test
    void mcpResourceRecordsNormalizeNulls() {
        McpResource.Resource resource = new McpResource.Resource(null, null, null, null, null);
        McpResource.Template template = new McpResource.Template(null, null, null, null, null);
        McpResource.Content content = new McpResource.Content(null, null, null, null);

        assertThat(resource.server()).isEmpty();
        assertThat(template.uriTemplate()).isEmpty();
        assertThat(content.text()).isEmpty();
    }
}
