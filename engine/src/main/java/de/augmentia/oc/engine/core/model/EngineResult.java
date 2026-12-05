package de.augmentia.oc.engine.core.model;

import de.augmentia.oc.engine.core.json.JsonValue;

/**
 * Result of a prompt execution in the QOC Engine.
 * Framework-neutral equivalent of Quarkus Engine.PromptResult.
 *
 * <p>The result is a closed set of terminal states. The accessor methods on
 * the interface are kept for compatibility with hosts that only need the
 * common projection (text/finish/tokens); state-specific data lives on the
 * nested records.</p>
 */
public sealed interface EngineResult {

    String text();

    String finish();

    long inputTokens();

    long outputTokens();

    default boolean failed() {
        return false;
    }

    default String errorMessage() {
        return null;
    }

    default boolean retryable() {
        return false;
    }

    default boolean paused() {
        return false;
    }

    default String approvalId() {
        return null;
    }

    default String approvalUrl() {
        return null;
    }

    default Option<JsonValue> structured() {
        return Option.none();
    }

    record Completed(String text, String finish, long inputTokens, long outputTokens,
                     Option<JsonValue> structured) implements EngineResult {
        public Completed {
            if (text == null) text = "";
            if (finish == null) finish = "COMPLETED";
            if (structured == null) structured = Option.none();
        }
    }

    record Failed(String errorMessage, boolean retryable) implements EngineResult {
        public Failed {
            if (errorMessage == null) errorMessage = "";
        }

        @Override public String text() { return ""; }
        @Override public String finish() { return "FAILED"; }
        @Override public long inputTokens() { return 0; }
        @Override public long outputTokens() { return 0; }
        @Override public boolean failed() { return true; }
        @Override public String errorMessage() { return errorMessage; }
        @Override public boolean retryable() { return retryable; }
    }

    record Cancelled() implements EngineResult {
        @Override public String text() { return ""; }
        @Override public String finish() { return "CANCELLED"; }
        @Override public long inputTokens() { return 0; }
        @Override public long outputTokens() { return 0; }
    }

    record Paused(String approvalId, String approvalUrl, String text) implements EngineResult {
        public Paused {
            if (approvalId == null || approvalId.isBlank()) {
                throw new IllegalArgumentException("approvalId must not be blank");
            }
            if (approvalUrl == null) approvalUrl = "";
            if (text == null) text = "";
        }

        @Override public String finish() { return "PAUSED"; }
        @Override public long inputTokens() { return 0; }
        @Override public long outputTokens() { return 0; }
        @Override public boolean paused() { return true; }
        @Override public String approvalId() { return approvalId; }
        @Override public String approvalUrl() { return approvalUrl; }
    }

    record Busy(String message) implements EngineResult {
        public Busy {
            if (message == null) message = "";
        }

        @Override public String text() { return ""; }
        @Override public String finish() { return "BUSY"; }
        @Override public long inputTokens() { return 0; }
        @Override public long outputTokens() { return 0; }
        @Override public String errorMessage() { return message; }
    }

    static EngineResult completed(String text, String finish, long inputTokens, long outputTokens) {
        return completed(text, finish, inputTokens, outputTokens, Option.none());
    }

    static EngineResult completed(String text, String finish, long inputTokens, long outputTokens,
                                  Option<JsonValue> structured) {
        return new Completed(text, finish, inputTokens, outputTokens,
                structured == null ? Option.none() : structured);
    }

    static EngineResult failed(String errorMessage, boolean retryable) {
        return new Failed(errorMessage, retryable);
    }

    static EngineResult cancelled() {
        return new Cancelled();
    }

    static EngineResult paused(String approvalId, String approvalUrl, String message) {
        return new Paused(approvalId, approvalUrl, message);
    }

    static EngineResult busy(String message) {
        return new Busy(message);
    }
}
