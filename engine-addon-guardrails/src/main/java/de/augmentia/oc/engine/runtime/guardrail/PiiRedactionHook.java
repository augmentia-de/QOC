package de.augmentia.oc.engine.runtime.guardrail;

import de.augmentia.oc.engine.core.contract.hook.EngineHook;
import de.augmentia.oc.engine.core.contract.hook.HookContexts;
import de.augmentia.oc.engine.core.contract.hook.HookResult;
import de.augmentia.oc.engine.core.contract.provider.ModelContent;
import de.augmentia.oc.engine.core.contract.provider.ModelEvent;
import de.augmentia.oc.engine.core.contract.provider.ModelMessage;
import de.augmentia.oc.engine.core.contract.provider.ModelRequest;
import de.augmentia.oc.engine.core.contract.provider.OutcomePayload;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Redacts common PII from the model boundary.
 *
 * <p>The hook replaces text in the request (system/messages/tool results) and
 * in streamed text events. It never mutates the engine transcript; the caller
 * applies the returned replacement.</p>
 */
public final class PiiRedactionHook implements EngineHook {

    public enum Kind {
        EMAIL,
        PHONE,
        CREDIT_CARD
    }

    private static final Pattern EMAIL = Pattern.compile(
            "(?i)\\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}\\b");
    private static final Pattern PHONE = Pattern.compile(
            "\\+?[0-9][0-9 ()-]{6,}[0-9]");
    private static final Pattern CREDIT_CARD = Pattern.compile(
            "\\b(?:\\d[ -]?){13,19}\\b");

    private final Set<Kind> kinds;
    private final String mask;

    public PiiRedactionHook() {
        this(EnumSet.allOf(Kind.class), "[REDACTED]");
    }

    public PiiRedactionHook(Set<Kind> kinds, String mask) {
        this.kinds = kinds == null || kinds.isEmpty() ? EnumSet.noneOf(Kind.class) : EnumSet.copyOf(kinds);
        this.mask = mask == null || mask.isBlank() ? "[REDACTED]" : mask;
    }

    @Override
    public String name() {
        return "pii-redaction";
    }

    @Override
    public HookResult beforeModelCall(HookContexts.BeforeModelCall context) {
        ModelRequest request = context.request();
        List<String> system = request.system().stream().map(this::redact).toList();
        List<ModelMessage> messages = request.messages().stream().map(this::redact).toList();
        return new HookResult.Replace<>(new ModelRequest(request.model(), system, messages,
                request.tools(), request.toolChoice(), request.generation(),
                request.providerOptions(), request.headers(), request.cacheKey()));
    }

    @Override
    public HookResult afterModelCall(HookContexts.AfterModelCall context) {
        List<ModelEvent> redacted = new ArrayList<>(context.events().size());
        for (ModelEvent event : context.events()) {
            redacted.add(switch (event) {
                case ModelEvent.TextDelta delta -> new ModelEvent.TextDelta(delta.blockId(), redact(delta.text()));
                case ModelEvent.TextEnded ended -> new ModelEvent.TextEnded(ended.blockId(), redact(ended.text()));
                default -> event;
            });
        }
        return new HookResult.Replace<>(List.copyOf(redacted));
    }

    private ModelMessage redact(ModelMessage message) {
        return switch (message) {
            case ModelMessage.User user -> new ModelMessage.User(redact(user.content()));
            case ModelMessage.Assistant assistant -> new ModelMessage.Assistant(redact(assistant.content()));
            case ModelMessage.ToolResult tool -> new ModelMessage.ToolResult(tool.callId(), tool.name(),
                    redact(tool.outcome()));
        };
    }

    private List<ModelContent> redact(List<ModelContent> content) {
        return content.stream().map(item -> item instanceof ModelContent.Text text
                ? new ModelContent.Text(redact(text.text())) : item).toList();
    }

    private OutcomePayload redact(OutcomePayload payload) {
        return payload instanceof OutcomePayload.Text text
                ? new OutcomePayload.Text(redact(text.text())) : payload;
    }

    private String redact(String text) {
        if (text == null || text.isEmpty()) return text;
        String result = text;
        if (kinds.contains(Kind.EMAIL)) result = EMAIL.matcher(result).replaceAll(mask);
        if (kinds.contains(Kind.CREDIT_CARD)) result = CREDIT_CARD.matcher(result).replaceAll(mask);
        if (kinds.contains(Kind.PHONE)) result = PHONE.matcher(result).replaceAll(mask);
        return result;
    }
}
