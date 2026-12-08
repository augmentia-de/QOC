package de.augmentia.qoc.team.port;

/** Answer produced through {@link TeamChatPort}. */
public record TeamChatResult(String text, String finish, long inputTokens, long outputTokens) {
    public TeamChatResult {
        if (text == null) text = "";
        if (finish == null || finish.isBlank()) finish = "stop";
        if (inputTokens < 0) inputTokens = 0;
        if (outputTokens < 0) outputTokens = 0;
    }
}
