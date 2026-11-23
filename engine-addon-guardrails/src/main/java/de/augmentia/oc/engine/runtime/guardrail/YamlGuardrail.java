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
 * A guardrail backed by YAML regex rules (see {@code guardrails.yaml}).
 *
 * <p>Input rules run before a tool call, output rules after it. Supported
 * actions are {@code block} (throw), {@code warn} (append the message) and
 * {@code redact} (replace matches with the configured replacement).</p>
 */
public final class YamlGuardrail implements Guardrail {

    private final String name;
    private final List<GuardrailRulesLoader.RuleDef> inputRules;
    private final List<GuardrailRulesLoader.RuleDef> outputRules;

    public YamlGuardrail(String name,
                         List<GuardrailRulesLoader.RuleDef> inputRules,
                         List<GuardrailRulesLoader.RuleDef> outputRules) {
        this.name = name;
        this.inputRules = inputRules == null ? List.of() : List.copyOf(inputRules);
        this.outputRules = outputRules == null ? List.of() : List.copyOf(outputRules);
    }

    @Override
    public String name() {
        return name;
    }

    /** Input rules, exposed for merging input/output definitions of the same name. */
    public List<GuardrailRulesLoader.RuleDef> inputRules() {
        return inputRules;
    }

    /** Output rules, exposed for merging input/output definitions of the same name. */
    public List<GuardrailRulesLoader.RuleDef> outputRules() {
        return outputRules;
    }

    @Override
    public ToolCall beforeToolCall(ToolContext context, ToolCall call) {
        if (call == null || call.input() == null) return call;
        String input = call.input().toString();
        for (GuardrailRulesLoader.RuleDef rule : inputRules) {
            if (!matches(rule, input)) continue;
            if ("block".equalsIgnoreCase(rule.action())) {
                throw new SecurityException(message(rule, "blocked tool input"));
            }
        }
        return call;
    }

    @Override
    public ToolResult afterToolCall(ToolContext context, ToolResult result) {
        if (result == null || result.content() == null || outputRules.isEmpty()) return result;
        List<ToolContent> out = new ArrayList<>();
        for (ToolContent item : result.content()) {
            if (!(item instanceof ToolContent.TextItem ti)) {
                out.add(item);
                continue;
            }
            String text = ti.text();
            for (GuardrailRulesLoader.RuleDef rule : outputRules) {
                if (!matches(rule, text)) continue;
                if ("block".equalsIgnoreCase(rule.action())) {
                    throw new SecurityException(message(rule, "blocked tool output"));
                } else if ("redact".equalsIgnoreCase(rule.action())) {
                    String replacement = rule.replacement() == null || rule.replacement().isBlank()
                            ? "[REDACTED]" : rule.replacement();
                    for (String pattern : rule.patterns()) {
                        text = Pattern.compile(pattern).matcher(text).replaceAll(replacement);
                    }
                } else if ("warn".equalsIgnoreCase(rule.action())) {
                    text = text + "\n\n[WARNING: " + message(rule, "rule matched") + "]";
                }
            }
            out.add(new ToolContent.TextItem(text));
        }
        return new ToolResult(result.output(), out, result.metadata());
    }

    private static boolean matches(GuardrailRulesLoader.RuleDef rule, String text) {
        for (String pattern : rule.patterns()) {
            if (Pattern.compile(pattern).matcher(text).find()) return true;
        }
        return false;
    }

    private static String message(GuardrailRulesLoader.RuleDef rule, String fallback) {
        return rule.message() == null || rule.message().isBlank() ? fallback : rule.message();
    }
}
