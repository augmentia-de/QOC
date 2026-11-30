package de.augmentia.oc.engine.runtime.tool.validation;

import de.augmentia.oc.engine.core.contract.tool.Hooks;
import de.augmentia.oc.engine.core.contract.tool.ToolCall;
import de.augmentia.oc.engine.core.contract.tool.ToolContext;
import de.augmentia.oc.engine.core.contract.tool.ToolResult;
import de.augmentia.oc.engine.core.model.ToolContent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ValidationHookTest {

    @TempDir
    Path tempDir;

    @Test
    void beforeToolCallReturnsCallUnchanged() {
        ValidationHook hook = new ValidationHook();
        ToolCall call = new ToolCall(de.augmentia.oc.engine.core.model.CallId.create(), new de.augmentia.oc.engine.core.model.ToolName("write"), null);
        ToolCall result = hook.beforeToolCall(null, call);
        assertThat(result).isSameAs(call);
    }

    @Test
    void afterToolCallWithNoPathReturnsResultUnchanged() {
        ValidationHook hook = new ValidationHook();
        ToolResult result = new ToolResult(null, List.of(new ToolContent.TextItem("ok")), Map.of());
        ToolResult hooked = hook.afterToolCall(null, result);
        assertThat(hooked).isSameAs(result);
    }

    @Test
    void afterToolCallWithNullResultReturnsNull() {
        ValidationHook hook = new ValidationHook();
        ToolResult hooked = hook.afterToolCall(null, null);
        assertThat(hooked).isNull();
    }

    @Test
    void detectsTodoInFile() throws Exception {
        Path file = tempDir.resolve("test.java");
        Files.writeString(file, "public class Foo {\n    // TODO: implement\n}\n");

        ValidationHook hook = new ValidationHook();
        ToolResult result = new ToolResult(null, List.of(new ToolContent.TextItem("Created " + file)),
                Map.of("path", file.toString()));
        ToolResult hooked = hook.afterToolCall(null, result);

        assertThat(hooked.content()).hasSize(2);
        String findings = ((ToolContent.TextItem) hooked.content().get(1)).text();
        assertThat(findings).contains("TODO/FIXME");
    }

    @Test
    void noFindingsForCleanFile() throws Exception {
        Path file = tempDir.resolve("clean.java");
        Files.writeString(file, "public class Foo {\n    public void bar() {}\n}\n");

        ValidationHook hook = new ValidationHook();
        ToolResult result = new ToolResult(null, List.of(new ToolContent.TextItem("Created " + file)),
                Map.of("path", file.toString()));
        ToolResult hooked = hook.afterToolCall(null, result);

        assertThat(hooked.content()).hasSize(1);
    }

    @Test
    void detectsInvalidUtf8() throws Exception {
        Path file = tempDir.resolve("bad.txt");
        Files.write(file, new byte[]{(byte) 0xFF, (byte) 0xFE});

        ValidationHook hook = new ValidationHook();
        ToolResult result = new ToolResult(null, List.of(new ToolContent.TextItem("Created " + file)),
                Map.of("path", file.toString()));
        ToolResult hooked = hook.afterToolCall(null, result);

        assertThat(hooked.content()).hasSize(2);
        String findings = ((ToolContent.TextItem) hooked.content().get(1)).text();
        assertThat(findings).contains("not valid UTF-8");
    }
}