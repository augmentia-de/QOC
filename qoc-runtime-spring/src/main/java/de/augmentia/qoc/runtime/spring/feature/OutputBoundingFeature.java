package de.augmentia.qoc.runtime.spring.feature;

import de.augmentia.oc.engine.core.eval.OutputBounding;
import de.augmentia.oc.engine.core.contract.tool.ToolResult;
import de.augmentia.oc.engine.core.model.ToolContent;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.ai.agent.Feature;
import org.springframework.ai.agent.tools.ToolCallInterceptor;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/**
 * Bounds oversized tool output with the QOC {@link OutputBounding} policy and
 * writes the full text to an artifact file the model can reference.
 */
public final class OutputBoundingFeature implements Feature {

    private final Path artifactDirectory;

    public OutputBoundingFeature(Path artifactDirectory) {
        if (artifactDirectory == null) throw new IllegalArgumentException("artifactDirectory must not be null");
        this.artifactDirectory = artifactDirectory;
    }

    @Override
    public void install(ExecutionPipeline.Builder pipeline) {
        pipeline.installInterceptor((ToolCallInterceptor) this::aroundToolCall);
    }

    private String aroundToolCall(ToolCallInterceptor.Joinpoint jp, String name, String arguments,
            ExecutionContext context) {
        String result = jp.proceed(name, arguments, context);
        if (result == null) result = "";
        Path reference = artifact(name, context);
        OutputBounding.Result bounded = OutputBounding.bound(ToolResult.of(result), reference.toString());
        if (!(bounded instanceof OutputBounding.Result.Truncated truncated)) {
            return result;
        }
        try {
            Files.createDirectories(this.artifactDirectory);
            Files.writeString(reference, truncated.fullText(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot store bounded tool output", e);
        }
        return text(truncated.result());
    }

    private Path artifact(String name, ExecutionContext context) {
        String safeName = name == null ? "tool" : name.replaceAll("[^A-Za-z0-9_-]", "_");
        return this.artifactDirectory.resolve(
                safeName + "-" + context.getRunId().sessionId() + "-" + UUID.randomUUID() + ".txt");
    }

    private static String text(ToolResult result) {
        StringBuilder out = new StringBuilder();
        for (ToolContent item : result.content()) {
            if (item instanceof ToolContent.TextItem text) {
                if (out.length() > 0) out.append('\n');
                out.append(text.text());
            }
        }
        return out.toString();
    }
}
