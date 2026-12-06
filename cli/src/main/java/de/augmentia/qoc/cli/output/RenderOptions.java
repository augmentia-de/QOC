package de.augmentia.qoc.cli.output;

/**
 * Rendering policy shared by all CLI commands.
 *
 * @param format         output format; AUTO is resolved by the caller
 * @param thinking       show ReasoningStarted/Delta/Ended
 * @param toolInput      show tool call arguments
 * @param verbose        show all diagnostic events (implies thinking/toolInput)
 * @param quiet          suppress streamed diagnostics; print only the result
 * @param maxToolOutput  maximum characters of a tool result (ignored by full)
 * @param full           never truncate tool results
 * @param color          emit ANSI colors (only used by PRETTY)
 */
public record RenderOptions(
        OutputFormat format,
        boolean thinking,
        boolean toolInput,
        boolean verbose,
        boolean quiet,
        int maxToolOutput,
        boolean full,
        boolean color
) {
    public RenderOptions {
        if (format == null) format = OutputFormat.AUTO;
        if (maxToolOutput < 0) maxToolOutput = 0;
    }

    public OutputFormat resolvedFormat() {
        if (format != OutputFormat.AUTO) return format;
        return System.console() != null ? OutputFormat.PRETTY : OutputFormat.PLAIN;
    }

    public boolean showThinking() {
        return thinking || verbose;
    }

    public boolean showToolInput() {
        return toolInput || verbose;
    }

    public boolean showLlm() {
        return verbose;
    }
}
