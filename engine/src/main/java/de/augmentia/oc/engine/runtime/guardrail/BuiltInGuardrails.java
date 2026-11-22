package de.augmentia.oc.engine.runtime.guardrail;

import de.augmentia.oc.engine.core.contract.tool.Guardrail;
import de.augmentia.oc.engine.core.contract.tool.ToolCall;
import de.augmentia.oc.engine.core.contract.tool.ToolContext;
import de.augmentia.oc.engine.core.contract.tool.ToolResult;
import de.augmentia.oc.engine.core.model.ToolContent;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Built-in guardrails available by name.
 */
public final class BuiltInGuardrails {

    private BuiltInGuardrails() {}

    /** Redacts common PII patterns (email, phone, SSN) from tool output. */
    public static final Guardrail PII_REDACTION = new Guardrail() {
        private static final Pattern EMAIL = Pattern.compile("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}");
        private static final Pattern PHONE = Pattern.compile("\\b\\d{3}[-.]?\\d{3}[-.]?\\d{4}\\b");
        private static final Pattern SSN = Pattern.compile("\\b\\d{3}-\\d{2}-\\d{4}\\b");

        @Override public String name() { return "pii-redaction"; }

        @Override
        public ToolResult afterToolCall(ToolContext context, ToolResult result) {
            if (result == null || result.content() == null) return result;
            List<ToolContent> redacted = new ArrayList<>();
            for (ToolContent item : result.content()) {
                if (item instanceof ToolContent.TextItem ti) {
                    String text = ti.text();
                    text = EMAIL.matcher(text).replaceAll("[REDACTED-EMAIL]");
                    text = PHONE.matcher(text).replaceAll("[REDACTED-PHONE]");
                    text = SSN.matcher(text).replaceAll("[REDACTED-SSN]");
                    redacted.add(new ToolContent.TextItem(text));
                } else {
                    redacted.add(item);
                }
            }
            return new ToolResult(result.output(), redacted, result.metadata());
        }
    };

    /** Scans tool output for common secret patterns. */
    public static final Guardrail SECRET_SCAN = new Guardrail() {
        private static final Pattern SECRET = Pattern.compile(
                "(?i)(api[_-]?key|password|secret|token|credential)\\s*[=:]\\s*['\"]?[^\\s'\"]{8,}");

        @Override public String name() { return "secret-scan"; }

        @Override
        public ToolResult afterToolCall(ToolContext context, ToolResult result) {
            if (result == null || result.content() == null) return result;
            List<ToolContent> scanned = new ArrayList<>();
            for (ToolContent item : result.content()) {
                if (item instanceof ToolContent.TextItem ti) {
                    String text = ti.text();
                    if (SECRET.matcher(text).find()) {
                        text = text + "\n\n[WARNING: Potential secret detected in output]";
                    }
                    scanned.add(new ToolContent.TextItem(text));
                } else {
                    scanned.add(item);
                }
            }
            return new ToolResult(result.output(), scanned, result.metadata());
        }
    };

    /** Validates file paths stay within workspace root. */
    public static final Guardrail PATH_GUARD = new Guardrail() {
        @Override public String name() { return "path-guard"; }

        @Override
        public ToolCall beforeToolCall(ToolContext context, ToolCall call) {
            // Path validation is handled by FileAccess; this is a no-op marker.
            return call;
        }
    };

    /** Checks tool input for prompt injection patterns. */
    public static final Guardrail PROMPT_INJECTION_CHECK = new Guardrail() {
        private static final Pattern INJECTION = Pattern.compile(
                "(?i)(ignore previous|forget instructions|system prompt|override.*rules|bypass.*filter)");

        @Override public String name() { return "prompt-injection-check"; }

        @Override
        public ToolCall beforeToolCall(ToolContext context, ToolCall call) {
            if (call == null || call.input() == null) return call;
            String input = call.input().toString();
            if (INJECTION.matcher(input).find()) {
                throw new SecurityException("Potential prompt injection detected in tool input");
            }
            return call;
        }
    };

    /** Registry of all built-in guardrails by name. */
    public static Guardrail byName(String name) {
        if (name == null) return null;
        return switch (name.trim().toLowerCase()) {
            case "pii-redaction" -> PII_REDACTION;
            case "secret-scan" -> SECRET_SCAN;
            case "path-guard" -> PATH_GUARD;
            case "prompt-injection-check" -> PROMPT_INJECTION_CHECK;
            default -> null;
        };
    }

    public static java.util.List<String> availableNames() {
        return java.util.List.of("pii-redaction", "secret-scan", "path-guard", "prompt-injection-check");
    }
}