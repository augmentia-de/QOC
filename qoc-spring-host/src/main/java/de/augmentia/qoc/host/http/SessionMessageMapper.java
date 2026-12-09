package de.augmentia.qoc.host.http;

import de.augmentia.oc.engine.core.json.JsonValues;
import de.augmentia.oc.engine.core.model.Content;
import de.augmentia.oc.engine.core.model.Message;
import de.augmentia.oc.engine.core.model.ToolCard;
import de.augmentia.oc.engine.core.model.ToolContent;
import de.augmentia.oc.engine.core.model.ToolState;
import de.augmentia.qoc.host.http.dto.MessageDto;
import de.augmentia.qoc.host.http.dto.ToolCardDto;

import java.util.ArrayList;
import java.util.List;

/**
 * JSON mapping of messages, ported from the Quarkus {@code SessionDtos}
 * (message part only).
 */
public final class SessionMessageMapper {

    private static final int MAX_RESULT_LENGTH = 800;

    private SessionMessageMapper() {
    }

    public static MessageDto message(Message message, boolean includeTools) {
        List<ToolCardDto> tools = new ArrayList<>();
        if (includeTools && message instanceof Message.AssistantMessage assistant) {
            for (Content content : assistant.content()) {
                if (content instanceof Content.ToolCardContent toolCardContent) {
                    ToolCard card = toolCardContent.card();
                    String input = "";
                    try {
                        Object value = JsonValues.toJava(card.input());
                        input = value == null ? "" : String.valueOf(value);
                    } catch (RuntimeException ignored) {
                        // the card keeps the raw input as empty text
                    }
                    String resultText = "";
                    boolean failed = false;
                    ToolState state = card.state();
                    if (state instanceof ToolState.Completed completed) {
                        resultText = text(completed.content());
                    } else if (state instanceof ToolState.Failed failedState) {
                        failed = true;
                        resultText = String.valueOf(failedState.error());
                    } else {
                        resultText = "(no result)";
                    }
                    if (resultText.length() > MAX_RESULT_LENGTH) {
                        resultText = resultText.substring(0, MAX_RESULT_LENGTH) + "…";
                    }
                    tools.add(new ToolCardDto(card.id().value(), card.name().value(), input, resultText, failed));
                }
            }
        }
        return new MessageDto(message.id().value(), message.getClass().getSimpleName(),
                text(message), tools, message.time() == null ? "" : message.time().toString());
    }

    private static String text(List<ToolContent> content) {
        StringBuilder builder = new StringBuilder();
        for (ToolContent item : content) {
            if (item instanceof ToolContent.TextItem text) {
                if (builder.length() > 0) builder.append('\n');
                builder.append(text.text());
            }
        }
        return builder.toString();
    }

    private static String text(Message message) {
        return switch (message) {
            case Message.UserMessage user -> user.text();
            case Message.SyntheticMessage synthetic -> synthetic.text();
            case Message.SystemMessage system -> system.text();
            case Message.SkillMessage skill -> skill.text();
            case Message.AssistantMessage assistant -> assistant.content().stream()
                    .filter(Content.TextContent.class::isInstance)
                    .map(item -> ((Content.TextContent) item).text())
                    .reduce("", String::concat);
            default -> "";
        };
    }
}
