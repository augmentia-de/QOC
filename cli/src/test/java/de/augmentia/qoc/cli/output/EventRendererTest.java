package de.augmentia.qoc.cli.output;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class EventRendererTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private record Captured(EventRenderer renderer, ByteArrayOutputStream out, ByteArrayOutputStream err) {}

    private static Captured renderer(OutputFormat format, boolean thinking, boolean toolInput,
                                     boolean quiet, boolean color) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        RenderOptions opts = new RenderOptions(format, thinking, toolInput, false, quiet,
                20, false, color);
        return new Captured(new EventRenderer(
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8),
                opts, MAPPER), out, err);
    }

    private static JsonNode event(String json) throws Exception {
        return MAPPER.readTree(json);
    }

    @Test
    void textModeKeepsTheLegacyShapeAndDoesNotDuplicateFinalText() throws Exception {
        Captured c = renderer(OutputFormat.TEXT, false, false, false, false);
        c.renderer().onEvent(event("{\"_type\":\"TextDelta\",\"text\":\"hi\"}"));
        c.renderer().onEvent(event("{\"_type\":\"TextEnded\"}"));
        c.renderer().onEvent(event("{\"_type\":\"ToolCallRequested\",\"name\":\"read\"}"));
        c.renderer().finish(event("{\"text\":\"hi\",\"finish\":\"NORMAL\",\"inputTokens\":1,\"outputTokens\":2}"), "s1");

        assertThat(c.out().toString(StandardCharsets.UTF_8)).isEqualTo("hi\n");
        assertThat(c.err().toString(StandardCharsets.UTF_8))
                .contains("[tool] read")
                .contains("[finish=NORMAL input=1 output=2 session=s1]");
    }

    @Test
    void prettyModeShowsToolAndResultBlocksWithoutDuplicatingText() throws Exception {
        Captured c = renderer(OutputFormat.PRETTY, false, false, false, false);
        c.renderer().onEvent(event("{\"_type\":\"ToolCallRequested\",\"name\":\"read\","
                + "\"input\":{\"path\":\"src/Foo.java\"}}"));
        c.renderer().onEvent(event("{\"_type\":\"ToolResultProvided\","
                + "\"outcome\":{\"_type\":\"Text\",\"text\":\"line1\\nline2\"}}"));
        c.renderer().finish(event("{\"text\":\"done\",\"finish\":\"NORMAL\"}"), "s1");

        String out = c.out().toString(StandardCharsets.UTF_8);
        assertThat(out).contains("⏺ Tool  read");
        assertThat(out).contains("path=src/Foo.java");
        assertThat(out).contains("⎿ line1");
        assertThat(out).contains("line2");
        assertThat(out).contains("done");
        assertThat(out).doesNotContain("\u001B[");
    }

    @Test
    void thinkingIsHiddenByDefaultAndShownWhenEnabled() throws Exception {
        Captured hidden = renderer(OutputFormat.PRETTY, false, false, false, false);
        hidden.renderer().onEvent(event("{\"_type\":\"ReasoningDelta\",\"text\":\"secret\"}"));
        assertThat(hidden.out().toString(StandardCharsets.UTF_8)).doesNotContain("secret");

        Captured shown = renderer(OutputFormat.PRETTY, true, false, false, false);
        shown.renderer().onEvent(event("{\"_type\":\"ReasoningStarted\"}"));
        shown.renderer().onEvent(event("{\"_type\":\"ReasoningDelta\",\"text\":\"secret\"}"));
        shown.renderer().onEvent(event("{\"_type\":\"ReasoningEnded\"}"));
        String out = shown.out().toString(StandardCharsets.UTF_8);
        assertThat(out).contains("Thinking").contains("secret");
    }

    @Test
    void toolInputIsOptIn() throws Exception {
        Captured hidden = renderer(OutputFormat.PRETTY, false, false, false, false);
        hidden.renderer().onEvent(event("{\"_type\":\"ToolCallRequested\",\"name\":\"read\","
                + "\"input\":{\"path\":\"src/Foo.java\"}}"));
        String hiddenOut = hidden.out().toString(StandardCharsets.UTF_8);
        assertThat(hiddenOut).contains("path=src/Foo.java");
        assertThat(hiddenOut).doesNotContain("\"path\" : \"src/Foo.java\"");

        Captured shown = renderer(OutputFormat.PRETTY, false, true, false, false);
        shown.renderer().onEvent(event("{\"_type\":\"ToolCallRequested\",\"name\":\"read\","
                + "\"input\":{\"path\":\"src/Foo.java\"}}"));
        assertThat(shown.out().toString(StandardCharsets.UTF_8))
                .contains("\"path\" : \"src/Foo.java\"");
    }

    @Test
    void jsonlEmitsOneEventPerLineAndAFinalResult() throws Exception {
        Captured c = renderer(OutputFormat.JSONL, false, false, false, false);
        c.renderer().onEvent(event("{\"_type\":\"TextDelta\",\"text\":\"hi\"}"));
        c.renderer().finish(event("{\"text\":\"hi\",\"finish\":\"NORMAL\","
                + "\"inputTokens\":1,\"outputTokens\":2}"), "s1");

        String[] lines = c.out().toString(StandardCharsets.UTF_8).strip().split("\\R");
        assertThat(lines).hasSize(2);
        assertThat(lines[0]).contains("\"_type\":\"TextDelta\"").contains("\"text\":\"hi\"");
        assertThat(lines[1]).contains("\"type\":\"result\"").contains("\"finish\":\"NORMAL\"");
    }

    @Test
    void jsonModeSuppressesEventsAndPrintsTheFinalObject() throws Exception {
        Captured c = renderer(OutputFormat.JSON, false, false, false, false);
        c.renderer().onEvent(event("{\"_type\":\"TextDelta\",\"text\":\"hi\"}"));
        c.renderer().finish(event("{\"text\":\"hi\",\"finish\":\"NORMAL\"}"), "s1");

        String out = c.out().toString(StandardCharsets.UTF_8);
        assertThat(out).contains("\"text\" : \"hi\"").contains("\"finish\" : \"NORMAL\"");
    }

    @Test
    void quietSuppressesDiagnosticsAndMetadata() throws Exception {
        Captured c = renderer(OutputFormat.PRETTY, true, true, true, false);
        c.renderer().onEvent(event("{\"_type\":\"ReasoningDelta\",\"text\":\"secret\"}"));
        c.renderer().onEvent(event("{\"_type\":\"ToolCallRequested\",\"name\":\"read\"}"));
        c.renderer().finish(event("{\"text\":\"done\",\"finish\":\"NORMAL\"}"), "s1");

        assertThat(c.out().toString(StandardCharsets.UTF_8)).isEqualTo("done\n");
        assertThat(c.err().toString(StandardCharsets.UTF_8)).isEmpty();
    }

    @Test
    void plainModeHasNoAnsiEvenWhenColorWouldBeAllowed() throws Exception {
        Captured c = renderer(OutputFormat.PLAIN, true, false, false, true);
        c.renderer().onEvent(event("{\"_type\":\"ReasoningStarted\"}"));
        c.renderer().onEvent(event("{\"_type\":\"TextDelta\",\"text\":\"hi\"}"));
        assertThat(c.out().toString(StandardCharsets.UTF_8)).doesNotContain("\u001B[");
    }

    @Test
    void markdownRendersToolInputAsCodeBlock() throws Exception {
        Captured c = renderer(OutputFormat.MARKDOWN, false, true, false, false);
        c.renderer().onEvent(event("{\"_type\":\"ToolCallRequested\",\"name\":\"read\","
                + "\"input\":{\"path\":\"src/Foo.java\"}}"));
        String out = c.out().toString(StandardCharsets.UTF_8);
        assertThat(out).contains("**Tool `read`**").contains("```json").contains("src/Foo.java");
    }

    @Test
    void toolResultsAreTruncatedByDefault() throws Exception {
        Captured c = renderer(OutputFormat.PRETTY, false, false, false, false);
        c.renderer().onEvent(event("{\"_type\":\"ToolResultProvided\","
                + "\"outcome\":{\"_type\":\"Text\",\"text\":\"123456789012345678901234567890\"}}"));
        String out = c.out().toString(StandardCharsets.UTF_8);
        assertThat(out).contains("…");
        assertThat(out).doesNotContain("123456789012345678901234567890");
    }
}
