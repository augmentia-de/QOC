package de.augmentia.oc.engine.adapter.langchain4j.tools;

import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.contract.tool.ToolOptions;
import de.augmentia.oc.engine.core.contract.tool.ToolSearch;
import de.augmentia.oc.engine.core.contract.tool.ToolSearchQuery;
import de.augmentia.oc.engine.core.contract.tool.ToolSnapshot;
import de.augmentia.oc.engine.core.json.Schema;
import de.augmentia.oc.engine.core.model.ToolName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class LangChain4jToolSearchTest {

    private static ToolDefinition definition(String name, String description) {
        return new ToolDefinition(new ToolName(name), description, Schema.obj(Map.of()),
                de.augmentia.oc.engine.core.model.Option.none(),
                (input, context) -> null, ToolOptions.defaults());
    }

    private static ToolSnapshot snapshot() {
        return new ToolSnapshot(Map.of(
                new ToolName("read"), definition("read", "Reads a file from disk"),
                new ToolName("web_search"), definition("web_search", "Searches the web"),
                new ToolName("write"), definition("write", "Writes a file")));
    }

    @Test
    void simpleSearchFindsToolsByTerms() {
        ToolSearch search = LangChain4jToolSearch.simple(5);

        assertThat(search.discover(ToolSearchQuery.of("search the web"), snapshot()))
                .extracting(ToolName::value)
                .contains("web_search")
                .doesNotContain("read");
    }

    @Test
    void respectsTheQueryLimit() {
        ToolSearch search = LangChain4jToolSearch.simple(5);

        assertThat(search.discover(ToolSearchQuery.of("file read write search web", 1), snapshot()))
                .hasSize(1);
    }

    @Test
    void blankQueryOrEmptySnapshotDiscoversNothing() {
        ToolSearch search = LangChain4jToolSearch.simple(5);

        assertThat(search.discover(ToolSearchQuery.of("   "), snapshot())).isEmpty();
        assertThat(search.discover(ToolSearchQuery.of("read"), new ToolSnapshot(Map.of()))).isEmpty();
        assertThat(search.discover(null, snapshot())).isEmpty();
    }

    @Test
    void onlyToolsFromTheSnapshotAreReturned() {
        ToolSearch search = LangChain4jToolSearch.simple(5);
        ToolSnapshot onlyRead = new ToolSnapshot(Map.of(
                new ToolName("read"), definition("read", "Reads a file from disk")));

        assertThat(search.discover(ToolSearchQuery.of("search the web"), onlyRead)).isEmpty();
    }

    @Test
    void rejectsNullStrategy() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new LangChain4jToolSearch(null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
