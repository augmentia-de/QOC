package de.augmentia.oc.engine.runtime.tool.agent;

import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.contract.tool.ToolOutcome;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.model.ToolContent;
import de.augmentia.oc.engine.core.port.runtime.AgentAuthoringPort;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentAuthoringToolsTest {

    private static final class FakePort implements AgentAuthoringPort {
        final List<AgentDefinition> defined = new ArrayList<>();
        final List<String> persisted = new ArrayList<>();
        final List<AgentInfo> agents = new ArrayList<>();

        @Override public void define(AgentDefinition definition) { defined.add(definition); }
        @Override public List<AgentInfo> list() { return List.copyOf(agents); }
        @Override public boolean isSubagent(String name) { return "subagent".equals(name); }
        @Override public void persist(String name, String markdown, String mode) {
            persisted.add(name + ":" + mode + ":" + markdown.contains("name: " + name));
        }
    }

    private static JsonValue args(Map<String, JsonValue> map) {
        return JsonValue.of(map);
    }

    private static String text(ToolOutcome outcome) {
        assertThat(outcome).isInstanceOf(ToolOutcome.Ok.class);
        return ((ToolOutcome.Ok) outcome).result().content().stream()
                .filter(c -> c instanceof ToolContent.TextItem)
                .map(c -> ((ToolContent.TextItem) c).text())
                .findFirst().orElse("");
    }

    @Test
    void createDefinesAgentInMemory() {
        FakePort port = new FakePort();
        ToolDefinition def = AgentCreateTool.definition(port);
        ToolOutcome outcome = def.execute().execute(args(Map.of(
                "name", JsonValue.of("reviewer"),
                "system", JsonValue.of("Review code"))), null);

        assertThat(text(outcome)).contains("created agent: reviewer").contains("in-memory");
        assertThat(port.defined).hasSize(1);
        assertThat(port.defined.get(0).name()).isEqualTo("reviewer");
        assertThat(port.defined.get(0).system()).isEqualTo("Review code");
        assertThat(port.persisted).isEmpty();
    }

    @Test
    void createPersistsWhenRequested() {
        FakePort port = new FakePort();
        ToolDefinition def = AgentCreateTool.definition(port);
        ToolOutcome outcome = def.execute().execute(args(Map.of(
                "name", JsonValue.of("local"),
                "persistent", JsonValue.of("LOCAL"))), null);

        assertThat(text(outcome)).contains("persisted: LOCAL");
        assertThat(port.persisted).containsExactly("local:LOCAL:true");
    }

    @Test
    void listReportsSubagents() {
        FakePort port = new FakePort();
        port.agents.add(new AgentAuthoringPort.AgentInfo("id-1", "subagent", false));
        ToolDefinition def = AgentListTool.definition(port);
        ToolOutcome outcome = def.execute().execute(args(Map.of()), null);

        assertThat(text(outcome)).contains("subagent [subagent]");
    }

    @Test
    void definitionsAreNullWithoutPort() {
        assertThat(AgentCreateTool.definition(null)).isNull();
        assertThat(AgentListTool.definition(null)).isNull();
    }
}
