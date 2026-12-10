package de.augmentia.oc.engine.http;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition.Agent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AgentMarkdownExporterTest {

    @TempDir
    Path dir;

    @Test
    void generatedMarkdownIsNotReimported() throws Exception {
        Agent a = new Agent("my-agent", "My Agent", "1.0.0", "core", "gpt-4o",
                0.3, 4096, 1.0, List.of("bash"), List.of(), List.of(), List.of(),
                false, true, "You are helpful.", null, "", List.of("admin"), "all", List.of(),
                100, 1.0, false, List.of(), "");
        AgentMarkdownExporter.write(dir, a);
        Path file = dir.resolve("my-agent.md");
        assertThat(Files.exists(file)).isTrue();
        String content = Files.readString(file);
        assertThat(content).contains("name: My Agent");
        assertThat(content).contains("qocGenerated: true");
        assertThat(content).contains("You are helpful.");
        // The JSON store is the SSOT. A lossy projection must not become a
        // second agent with defaults when the loader scans the directory.
        assertThat(AgentMarkdownLoader.parseContent(content, "my-agent")).isNull();
    }

    @Test
    void loadDirectorySkipsGeneratedButKeepsPlainMarkdownAgents() throws Exception {
        Files.writeString(dir.resolve("plain.md"), """
                ---
                name: Plain Agent
                ---
                You are plain.
                """);
        Agent generated = new Agent("generated-agent", "Generated Agent", "1.0.0", "", "",
                0.3, 4096, 1.0, List.of(), List.of(), List.of(), List.of(),
                false, true, "Generated.", null, "", List.of("*"), "all", List.of(),
                10, 1.0, false, List.of(), "");
        AgentMarkdownExporter.write(dir, generated);

        assertThat(AgentMarkdownLoader.loadDirectory(dir))
                .extracting(EngineConfig.AgentConfig::name)
                .containsExactly("Plain Agent");
    }
}
