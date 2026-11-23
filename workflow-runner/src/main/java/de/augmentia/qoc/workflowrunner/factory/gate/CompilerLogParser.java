package de.augmentia.qoc.workflowrunner.factory.gate;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses compiler diagnostics from build output (javac / Maven).
 */
public final class CompilerLogParser {

    private CompilerLogParser() {}

    public record Diagnostic(String file, int line, String code, String message) {}

    private static final Pattern JAVAC = Pattern.compile("^(.+?\\.java):(\\d+):\\s*(?:error|warning):\\s*(.+)$");
    private static final Pattern MAVEN = Pattern.compile("^\\[ERROR\\]\\s+(.+?\\.java):\\[(\\d+)(?:,\\d+)?\\]\\s+(.+)$");
    private static final Pattern GENERIC = Pattern.compile("^(.+?\\.java):(\\d+):\\s*(.+)$");

    public static List<Diagnostic> parse(String output) {
        List<Diagnostic> out = new ArrayList<>();
        if (output == null) return out;
        for (String line : output.split("\\R")) {
            Matcher m = JAVAC.matcher(line);
            if (!m.matches()) m = MAVEN.matcher(line);
            if (!m.matches()) m = GENERIC.matcher(line);
            if (!m.matches()) continue;
            String file = m.group(1).trim();
            int lineNo = parseInt(m.group(2));
            String message = m.group(3).trim();
            String code = extractCode(message);
            out.add(new Diagnostic(file, lineNo, code, message));
        }
        return out;
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String extractCode(String message) {
        // Prefer a leading bracketed code like [ERROR] or an uppercase token.
        var m = java.util.regex.Pattern.compile("^\\[([A-Za-z0-9_]+)\\]").matcher(message);
        if (m.find()) return m.group(1);
        return "COMPILE_ERROR";
    }
}